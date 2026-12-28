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
     * [needsIcon] skips icon rendering where the answer
     * cannot matter (exact popular-table packages).
     */
    fun extract(
        apps: List<DikcizLaunchableApp>,
        ownerText: (String) -> List<String>,
        needsIcon: (String) -> Boolean,
    ): Map<String, DikcizAppClassifierSignals> {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            refresh(apps.mapTo(mutableSetOf()) { it.packageName }, needsIcon)
        }
        return apps.associate { app ->
            val entry = cache[app.packageName]
            val basic = basicSignals(app, ownerText(app.packageName))
            app.serializedTargetKey to if (entry == null) {
                basic
            } else {
                basic.copy(
                    androidCategory = entry.androidCategory,
                    manifestFlags = entry.manifestFlags,
                    descriptionText = entry.description,
                    iconFeatures = entry.icon,
                )
            }
        }
    }

    private fun refresh(
        packages: Set<String>,
        needsIcon: (String) -> Boolean,
    ) {
        if (packages.isEmpty()) return
        val single = packages.singleOrNull()
        val stale = installed(packages, single).filter { info ->
            cache[info.packageName]?.versionCode !=
                PackageInfoCompat.getLongVersionCode(info)
        }
        if (stale.isEmpty()) return
        val capabilities = queryCapabilities(
            stale.singleOrNull()?.packageName,
        )
        for (info in stale) {
            cache[info.packageName] = entryFor(
                info,
                capabilities[info.packageName].orEmpty(),
                needsIcon(info.packageName),
            )
        }
    }

    // detekt: platform boundary - a failed package read
    // means no manifest signals, never a crash
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun installed(
        packages: Set<String>,
        single: String?,
    ): List<PackageInfo> = try {
        if (single != null) {
            listOf(
                packageManager.getPackageInfo(
                    single, PackageManager.GET_PERMISSIONS,
                ),
            )
        } else {
            packageManager.getInstalledPackages(
                PackageManager.GET_PERMISSIONS,
            ).filter { it.packageName in packages }
        }
    } catch (exception: PackageManager.NameNotFoundException) {
        emptyList()
    } catch (exception: RuntimeException) {
        emptyList()
    }

    private fun entryFor(
        info: PackageInfo,
        capabilities: Set<DikcizAppCapability>,
        withIcon: Boolean,
    ): Entry {
        val application = info.applicationInfo
        val flags = if (application != null && isGame(application)) {
            capabilities + DikcizAppCapability.GAME
        } else {
            capabilities
        }
        return Entry(
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            androidCategory = application?.category
                ?: ApplicationInfo.CATEGORY_UNDEFINED,
            manifestFlags = DikcizManifestFlags(
                capabilities = flags,
                permissionBits = info.requestedPermissions.orEmpty()
                    .map { it.substringAfterLast('.') }
                    .filterTo(mutableSetOf()) {
                        it in INFORMATIVE_PERMISSIONS
                    },
            ),
            description = application?.let { description(it) },
            icon = application?.takeIf { withIcon }?.let { icon(it) },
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
            packageManager.queryIntentActivities(
                intent.setPackage(onlyPackage), PackageManager.MATCH_ALL,
            ).forEach { add(it.activityInfo.packageName, capability) }
        }
        for ((capability, action) in SERVICE_PROBES) {
            packageManager.queryIntentServices(
                Intent(action).setPackage(onlyPackage),
                PackageManager.MATCH_ALL,
            ).forEach { add(it.serviceInfo.packageName, capability) }
        }
        return found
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
        )

    companion object {
        /** Signals that need no PackageManager call. */
        fun basicSignals(
            app: DikcizLaunchableApp,
            ownerNotesTags: List<String> = emptyList(),
        ): DikcizAppClassifierSignals = DikcizAppClassifierSignals(
            packageName = app.packageName,
            label = app.originalLabel ?: app.label,
            androidCategory = app.androidCategory,
            ownerNotesTags = ownerNotesTags,
        )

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
        )

        private val SERVICE_PROBES = listOf(
            DikcizAppCapability.IME to "android.view.InputMethod",
            DikcizAppCapability.VPN to "android.net.VpnService",
            DikcizAppCapability.AUTOFILL to
                "android.service.autofill.AutofillService",
            DikcizAppCapability.NFC_HCE to
                "android.nfc.cardemulation.action.HOST_APDU_SERVICE",
        )

        private const val ANY_WEB_ADDRESS = "https://example.invalid"
        private const val ACTION_STILL_IMAGE_CAMERA =
            "android.media.action.STILL_IMAGE_CAMERA"
        private const val ACTION_SHOW_ALARMS =
            "android.intent.action.SHOW_ALARMS"
        private const val MAXIMUM_DESCRIPTION_CHARACTERS = 2_000
    }
}
