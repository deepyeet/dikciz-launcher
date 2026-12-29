package org.fossify.home.dikciz

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import androidx.core.content.pm.PackageInfoCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * What the on-device classifier knows about one installed
 * app copy (DW-7). Everything except [packageName] and
 * [label] is optional: a signal that is not available is
 * simply absent, never guessed.
 */
internal data class DikcizAppClassifierSignals(
    val packageName: String,
    /** The app's own label, not an owner rename. */
    val label: String,
    /** `ApplicationInfo.category`; -1 when undeclared. */
    val androidCategory: Int = -1,
    val manifestFlags: DikcizManifestFlags = DikcizManifestFlags(),
    /** `loadDescription` text; most apps declare none. */
    val descriptionText: String? = null,
    val iconFeatures: DikcizIconVisualFeatures? = null,
    /** The owner's `frecency.notes` and `tags` for the package. */
    val ownerNotesTags: List<String> = emptyList(),
    /**
     * Launchable activity class (CL-6/CL-7): already
     * resolved on the launchable app, so reading it costs
     * zero PackageManager calls. Feeds game-engine roles
     * and `main_act:` features.
     */
    val mainActivityClass: String? = null,
)

/** Manifest-derived capabilities and permission bits. */
internal data class DikcizManifestFlags(
    val capabilities: Set<DikcizAppCapability> = emptySet(),
    /** Short names, filtered to the model's informative set. */
    val permissionBits: Set<String> = emptySet(),
)

/**
 * A capability an app's manifest declares. [modelRole]
 * names an unambiguous role in the model's role table;
 * [softDomain] is evidence that only counts when the
 * keyword model agrees with it, because many unrelated
 * apps declare the same thing.
 */
internal enum class DikcizAppCapability(
    val modelRole: String? = null,
    val softDomain: DikcizAppDomain? = null,
    /**
     * CL-6 deterministic Android-spec role whose domain is
     * fixed by the platform contract itself (not learned,
     * not in the model asset's role table, which predates
     * these rules; CL-11 may fold them into the table).
     */
    val explicitDomain: DikcizAppDomain? = null,
) {
    DIAL(modelRole = "dialer"),
    SMS(softDomain = DikcizAppDomain.Messaging),
    MAIL(softDomain = DikcizAppDomain.Email),
    BROWSER(modelRole = "browser"),
    CAMERA(modelRole = "camera"),
    GEO(softDomain = DikcizAppDomain.MapsNavigation),
    ALARM(softDomain = DikcizAppDomain.DeviceTools),
    AUDIO_VIEW(softDomain = DikcizAppDomain.MusicStreaming),
    VIDEO_VIEW(softDomain = DikcizAppDomain.VideoStreaming),
    PDF(softDomain = DikcizAppDomain.OfficeDocsPdf),
    HOME(softDomain = DikcizAppDomain.DeviceTools),
    IME(modelRole = "ime"),
    VPN(modelRole = "vpn"),
    AUTOFILL(softDomain = DikcizAppDomain.PasswordAuth),
    NFC_HCE(softDomain = DikcizAppDomain.PaymentsWallet),
    GAME(modelRole = "game"),

    // CL-6 deterministic Android-spec roles.
    GAME_ENGINE(explicitDomain = DikcizAppDomain.GamesActionRpg),
    GAMES_APP_ID(explicitDomain = DikcizAppDomain.GamesActionRpg),
    CAR_NAVIGATION(explicitDomain = DikcizAppDomain.MapsNavigation),
    EPUB_VIEW(explicitDomain = DikcizAppDomain.BooksComics),

    // CL-6 soft capabilities: count only with model agreement.
    MEDIA_SESSION(softDomain = DikcizAppDomain.MusicStreaming),
    HEALTH_CONNECT(softDomain = DikcizAppDomain.MedicalWellness),
    INSTALL_PACKAGES(softDomain = DikcizAppDomain.RetailMarketplace),
    PRINT_SERVICE(softDomain = DikcizAppDomain.DeviceTools),
    ACCESSIBILITY_SERVICE(softDomain = DikcizAppDomain.DeviceTools),
    QS_TILE(softDomain = DikcizAppDomain.DeviceTools),
}

/**
 * Reads [DikcizAppClassifierSignals] from PackageManager
 * with the `QUERY_ALL_PACKAGES` the launcher already holds.
 * One installed-package call plus a fixed number of
 * capability queries for a whole batch, whatever its size;
 * results are kept per package until its version code
 * changes. PackageManager work never runs on the main
 * thread: a main-thread call answers from what is cached.
 */
internal class DikcizAppFeatureExtractor(context: Context) {
    private class Entry(
        val versionCode: Long,
        val androidCategory: Int,
        val manifestFlags: DikcizManifestFlags,
        val description: String?,
        val icon: DikcizIconVisualFeatures?,
    )

    private val packageManager = context.packageManager
    private val cache = ConcurrentHashMap<String, Entry>()

    /**
     * Signals for [apps], keyed by serialized target key.
     * [ownerText] supplies the owner's notes and tags;
     * [needsDetail] is false where the answer cannot
     * matter (exact popular-table packages): those skip
     * PackageManager and icon rendering entirely (CL-6).
     */
    fun extract(
        apps: List<DikcizLaunchableApp>,
        ownerText: (String) -> List<String>,
        needsDetail: (String) -> Boolean,
    ): Map<String, DikcizAppClassifierSignals> {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            refresh(
                apps.mapTo(mutableSetOf()) { it.packageName }
                    .filterTo(mutableSetOf()) { needsDetail(it) },
            )
        }
        return apps.associate { app ->
            val entry = cache[app.packageName]
            val basic = basicSignals(app, ownerText(app.packageName))
            app.serializedTargetKey to if (entry == null) {
                basic
            } else {
                basic.copy(
                    androidCategory = entry.androidCategory,
                    manifestFlags = entry.manifestFlags.copy(
                        capabilities = entry.manifestFlags.capabilities +
                            basic.manifestFlags.capabilities,
                    ),
                    descriptionText = entry.description,
                    iconFeatures = entry.icon,
                )
            }
        }
    }

    private fun refresh(packages: Set<String>) {
        if (packages.isEmpty()) return
        // CL-6: per-package reads with minimal flags
        // (GET_PERMISSIONS | GET_META_DATA, API 26+ safe).
        // No bulk getInstalledPackages parcel, no signing
        // certificates, no shortcut queries. A package that
        // vanished or throws simply keeps basic signals.
        val stale = packages.mapNotNull { packageName ->
            packageInfo(packageName)?.takeIf { info ->
                cache[info.packageName]?.versionCode !=
                    PackageInfoCompat.getLongVersionCode(info)
            }
        }
        if (stale.isEmpty()) return
        val capabilities = queryCapabilities(
            stale.singleOrNull()?.packageName,
        )
        for (info in stale) {
            cache[info.packageName] = entryFor(
                info,
                capabilities[info.packageName].orEmpty(),
            )
        }
    }

    // detekt: platform boundary - a failed package read
    // means no manifest signals, never a crash
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun packageInfo(packageName: String): PackageInfo? = try {
        packageManager.getPackageInfo(
            packageName,
            PackageManager.GET_PERMISSIONS or
                PackageManager.GET_META_DATA,
        )
    } catch (exception: PackageManager.NameNotFoundException) {
        null
    } catch (exception: RuntimeException) {
        null
    }

    private fun entryFor(
        info: PackageInfo,
        capabilities: Set<DikcizAppCapability>,
    ): Entry {
        val application = info.applicationInfo
        val requested = info.requestedPermissions.orEmpty().toList()
        var flags = capabilities
        if (application != null && isGame(application)) {
            flags += DikcizAppCapability.GAME
        }
        // Key presence only; the value is never read.
        if (application?.metaData?.containsKey(GAMES_APP_ID_KEY) ==
            true
        ) {
            flags += DikcizAppCapability.GAMES_APP_ID
        }
        if (requested.any { it.startsWith(HEALTH_PERMISSION_PREFIX) }) {
            flags += DikcizAppCapability.HEALTH_CONNECT
        }
        // Installing packages is a store signal only with
        // the APK-view handler to go with the permission.
        if (DikcizAppCapability.INSTALL_PACKAGES in flags &&
            "android.permission.REQUEST_INSTALL_PACKAGES" !in requested
        ) {
            flags -= DikcizAppCapability.INSTALL_PACKAGES
        }
        val bits = requested
            .map { it.substringAfterLast('.') }
            .filterTo(mutableSetOf()) { it in INFORMATIVE_PERMISSIONS }
        if (requested.any { it.startsWith(HEALTH_PERMISSION_PREFIX) }) {
            bits += HEALTH_SUMMARY_BIT
        }
        return Entry(
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            androidCategory = application?.category
                ?: ApplicationInfo.CATEGORY_UNDEFINED,
            manifestFlags = DikcizManifestFlags(
                capabilities = flags,
                permissionBits = bits,
            ),
            description = application?.let { description(it) },
            icon = application?.let { icon(it) },
        )
    }

    @Suppress("DEPRECATION")
    private fun isGame(application: ApplicationInfo): Boolean =
        application.category == ApplicationInfo.CATEGORY_GAME ||
            application.flags and ApplicationInfo.FLAG_IS_GAME != 0

    // detekt: platform boundary - another package's
    // resources may fail to load in any runtime way
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun description(application: ApplicationInfo): String? = try {
        application.loadDescription(packageManager)
            ?.toString()
            ?.take(MAXIMUM_DESCRIPTION_CHARACTERS)
    } catch (exception: RuntimeException) {
        null
    }

    // detekt: platform boundary - another package's icon
    // may fail to load or draw in any runtime way
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun icon(
        application: ApplicationInfo,
    ): DikcizIconVisualFeatures? = try {
        DikcizIconVisualFeatures.of(
            application.loadIcon(packageManager),
        )
    } catch (exception: RuntimeException) {
        null
    }

    /**
     * Package -> declared capabilities, from one query per
     * capability; [onlyPackage] narrows a single-app pass.
     */
    private fun queryCapabilities(
        onlyPackage: String?,
    ): Map<String, Set<DikcizAppCapability>> {
        val found = mutableMapOf<String, MutableSet<DikcizAppCapability>>()
        fun add(packageName: String, capability: DikcizAppCapability) {
            found.getOrPut(packageName) { mutableSetOf() } += capability
        }
        for ((capability, intent) in activityProbes()) {
            queryActivities(intent.setPackage(onlyPackage))
                .forEach { add(it, capability) }
        }
        for ((capability, intent) in serviceProbes()) {
            queryServices(intent.setPackage(onlyPackage))
                .forEach { add(it, capability) }
        }
        return found
    }

    // detekt: platform boundary - one failing probe must
    // not lose the rest of the batch
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun queryActivities(intent: Intent): List<String> = try {
        packageManager.queryIntentActivities(
            intent, PackageManager.MATCH_ALL,
        ).map { it.activityInfo.packageName }
    } catch (exception: RuntimeException) {
        emptyList()
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun queryServices(intent: Intent): List<String> = try {
        packageManager.queryIntentServices(
            intent, PackageManager.MATCH_ALL,
        ).map { it.serviceInfo.packageName }
    } catch (exception: RuntimeException) {
        emptyList()
    }

    private fun activityProbes(): List<Pair<DikcizAppCapability, Intent>> =
        listOf(
            DikcizAppCapability.DIAL to
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:")),
            DikcizAppCapability.SMS to
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            DikcizAppCapability.MAIL to
                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")),
            // A reserved host: only handlers for any web
            // address match, not apps with their own links.
            DikcizAppCapability.BROWSER to
                Intent(Intent.ACTION_VIEW, Uri.parse(ANY_WEB_ADDRESS))
                    .addCategory(Intent.CATEGORY_BROWSABLE),
            DikcizAppCapability.CAMERA to
                Intent(ACTION_STILL_IMAGE_CAMERA),
            DikcizAppCapability.GEO to
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")),
            DikcizAppCapability.ALARM to Intent(ACTION_SHOW_ALARMS),
            DikcizAppCapability.AUDIO_VIEW to
                Intent(Intent.ACTION_VIEW).setType("audio/*"),
            DikcizAppCapability.VIDEO_VIEW to
                Intent(Intent.ACTION_VIEW).setType("video/*"),
            DikcizAppCapability.PDF to
                Intent(Intent.ACTION_VIEW).setType("application/pdf"),
            DikcizAppCapability.HOME to
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME),
            DikcizAppCapability.EPUB_VIEW to
                Intent(Intent.ACTION_VIEW)
                    .setType("application/epub+zip"),
            DikcizAppCapability.EPUB_VIEW to
                Intent(Intent.ACTION_VIEW)
                    .setType("application/x-cbz"),
            DikcizAppCapability.INSTALL_PACKAGES to
                Intent(Intent.ACTION_VIEW)
                    .setType("application/vnd.android.package-archive"),
            DikcizAppCapability.HEALTH_CONNECT to
                Intent(ACTION_HEALTH_RATIONALE),
        )

    private fun serviceProbes(): List<Pair<DikcizAppCapability, Intent>> =
        SERVICE_PROBES.map { (capability, action) ->
            capability to Intent(action)
        } + listOf(
            DikcizAppCapability.CAR_NAVIGATION to
                Intent(ACTION_CAR_APP_SERVICE)
                    .addCategory(CATEGORY_CAR_NAVIGATION),
        )

    companion object {
        /** Signals that need no PackageManager call. */
        fun basicSignals(
            app: DikcizLaunchableApp,
            ownerNotesTags: List<String> = emptyList(),
        ): DikcizAppClassifierSignals {
            val mainClass = mainActivityClass(app)
            return DikcizAppClassifierSignals(
                packageName = app.packageName,
                label = app.originalLabel ?: app.label,
                androidCategory = app.androidCategory,
                manifestFlags = DikcizManifestFlags(
                    capabilities = if (
                        mainClass != null && isGameEngine(mainClass)
                    ) {
                        setOf(DikcizAppCapability.GAME_ENGINE)
                    } else {
                        emptySet()
                    },
                ),
                ownerNotesTags = ownerNotesTags,
                mainActivityClass = mainClass,
            )
        }

        /**
         * The launchable activity class from the flattened
         * component string (`pkg/cls` or `pkg/.Main`), so
         * pure logic never calls Android methods on
         * ComponentName. Alias targets win over the alias.
         */
        fun mainActivityClass(app: DikcizLaunchableApp): String? {
            val flattened = app.targetComponentString
            val className = flattened.substringAfter('/', "")
            if (className.isEmpty()) return null
            return if (className.startsWith(".")) {
                app.packageName + className
            } else {
                className
            }
        }

        /** Verified game-engine launchable activities (CL-6). */
        fun isGameEngine(className: String): Boolean =
            className in GAME_ENGINE_CLASSES ||
                className.startsWith("org.cocos2dx.")

        /**
         * The permission names the model learned from; the
         * same set as `INFORMATIVE_PERMISSIONS` in
         * `build_real_corpus.py`.
         */
        val INFORMATIVE_PERMISSIONS = setOf(
            "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION",
            "BODY_SENSORS", "CALL_PHONE", "CAMERA", "NFC",
            "READ_CALENDAR", "READ_CONTACTS", "READ_SMS",
            "RECORD_AUDIO", "SEND_SMS", "ACTIVITY_RECOGNITION",
            "BLUETOOTH_CONNECT", "USE_BIOMETRIC",
            "FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "FOREGROUND_SERVICE_LOCATION",
            "FOREGROUND_SERVICE_CONNECTED_DEVICE",
            "FOREGROUND_SERVICE_HEALTH",
            // CL-6 additions (18 -> 22 with the health
            // summary bit below). BIND_VPN_SERVICE /
            // BIND_AUTOFILL_SERVICE are service-declaration
            // permissions, not requestedPermissions, and
            // those roles already have capability probes.
            "REQUEST_INSTALL_PACKAGES",
            "MANAGE_EXTERNAL_STORAGE", "BLUETOOTH_SCAN",
            HEALTH_SUMMARY_BIT,
        )

        /** Summary bit for any `android.permission.health.*`. */
        const val HEALTH_SUMMARY_BIT = "HEALTH_CONNECT"

        private val SERVICE_PROBES = listOf(
            DikcizAppCapability.IME to "android.view.InputMethod",
            DikcizAppCapability.VPN to "android.net.VpnService",
            DikcizAppCapability.AUTOFILL to
                "android.service.autofill.AutofillService",
            DikcizAppCapability.NFC_HCE to
                "android.nfc.cardemulation.action.HOST_APDU_SERVICE",
            DikcizAppCapability.MEDIA_SESSION to
                "android.media.browse.MediaBrowserService",
            DikcizAppCapability.MEDIA_SESSION to
                "androidx.media3.session.MediaSessionService",
            DikcizAppCapability.PRINT_SERVICE to
                "android.printservice.PrintService",
            DikcizAppCapability.ACCESSIBILITY_SERVICE to
                "android.accessibilityservice.AccessibilityService",
            DikcizAppCapability.QS_TILE to
                "android.service.quicksettings.action.QS_TILE",
        )

        private val GAME_ENGINE_CLASSES = setOf(
            "com.unity3d.player.UnityPlayerActivity",
            "org.godotengine.godot.Godot",
            "com.epicgames.ue4.GameActivity",
            "com.epicgames.unreal.GameActivity",
            "com.badlogic.gdx.backends.android.AndroidApplication",
        )
        private const val GAMES_APP_ID_KEY =
            "com.google.android.gms.games.APP_ID"
        private const val HEALTH_PERMISSION_PREFIX =
            "android.permission.health."
        private const val ACTION_HEALTH_RATIONALE =
            "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"
        private const val ACTION_CAR_APP_SERVICE =
            "androidx.car.app.CarAppService"
        private const val CATEGORY_CAR_NAVIGATION =
            "androidx.car.app.category.NAVIGATION"

        private const val ANY_WEB_ADDRESS = "https://example.invalid"
        private const val ACTION_STILL_IMAGE_CAMERA =
            "android.media.action.STILL_IMAGE_CAMERA"
        private const val ACTION_SHOW_ALARMS =
            "android.intent.action.SHOW_ALARMS"
        private const val MAXIMUM_DESCRIPTION_CHARACTERS = 2_000
    }
}
