package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * DW-7 extractor: manifest evidence is read off main,
 * only informative permissions are kept, and a result is
 * reused until the package's version code changes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DikcizAppFeatureExtractorTest {

    private val context: Context =
        ApplicationProvider.getApplicationContext()
    private val packageName = "com.example.phone"
    private val component =
        ComponentName(packageName, "$packageName.Main")
    private val app = DikcizLaunchableApp(
        label = "My rename",
        originalLabel = "Phone",
        component = component,
        packageName = packageName,
        componentString = component.flattenToString(),
        userSerialNumber = 0,
    )

    private fun install(version: Long, vararg permissions: String) {
        val info = PackageInfo()
        info.packageName = packageName
        info.longVersionCode = version
        info.requestedPermissions = arrayOf(*permissions)
        info.applicationInfo = ApplicationInfo().also {
            it.packageName = this.packageName
            it.category = ApplicationInfo.CATEGORY_MAPS
        }
        shadowOf(context.packageManager).installPackage(info)
    }

    private fun declareDialer() {
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(component)
        packages.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_DIAL).apply {
                addDataScheme("tel")
            },
        )
    }

    private fun offMain(
        extractor: DikcizAppFeatureExtractor,
        target: DikcizLaunchableApp = app,
    ): DikcizAppClassifierSignals {
        val executor = Executors.newSingleThreadExecutor()
        return try {
            executor.submit(
                Callable {
                    extractor.extract(
                        listOf(target), { listOf("work line") }, { true },
                    )
                },
            ).get().getValue(target.serializedTargetKey)
        } finally {
            executor.shutdown()
        }
    }

    private fun launchable(
        pkg: String,
        className: String = "$pkg.Main",
    ): DikcizLaunchableApp {
        val component = ComponentName(pkg, className)
        return DikcizLaunchableApp(
            label = pkg,
            component = component,
            packageName = pkg,
            componentString = component.flattenToString(),
            userSerialNumber = 0,
        )
    }

    private fun installPackage(
        pkg: String,
        version: Long = 1,
        permissions: Array<String> = emptyArray(),
        metaData: Bundle? = null,
    ) {
        val info = PackageInfo()
        info.packageName = pkg
        info.longVersionCode = version
        info.requestedPermissions = permissions
        info.applicationInfo = ApplicationInfo().also {
            it.packageName = pkg
            it.metaData = metaData
        }
        shadowOf(context.packageManager).installPackage(info)
    }

    @Test
    fun readsManifestEvidenceOffMainOnly() {
        install(
            1,
            "android.permission.CAMERA",
            "android.permission.INTERNET",
        )
        declareDialer()
        val extractor = DikcizAppFeatureExtractor(context)

        // On the main thread nothing is read.
        val onMain = extractor.extract(
            listOf(app), { emptyList() }, { true },
        ).getValue(app.serializedTargetKey)
        assertEquals(DikcizManifestFlags(), onMain.manifestFlags)
        assertEquals("Phone", onMain.label)

        val signals = offMain(extractor)
        assertEquals("Phone", signals.label)
        assertEquals(listOf("work line"), signals.ownerNotesTags)
        assertEquals(
            ApplicationInfo.CATEGORY_MAPS, signals.androidCategory,
        )
        assertEquals(
            DikcizManifestFlags(
                capabilities = setOf(DikcizAppCapability.DIAL),
                permissionBits = setOf("CAMERA"),
            ),
            signals.manifestFlags,
        )
    }

    @Test
    fun popularPackagesSkipPackageManager() {
        install(1, "android.permission.CAMERA")
        declareDialer()
        val extractor = DikcizAppFeatureExtractor(context)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val signals = executor.submit(
                Callable {
                    extractor.extract(
                        listOf(app), { emptyList() }, { false },
                    )
                },
            ).get().getValue(app.serializedTargetKey)
            // needsDetail=false (popular table): basic only.
            assertEquals(DikcizManifestFlags(), signals.manifestFlags)
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun deterministicRolesAndSoftCapabilities() {
        val packages = shadowOf(context.packageManager)
        // Game engine from the component alone, zero PM.
        val engine = launchable(
            "com.example.game",
            "com.unity3d.player.UnityPlayerActivity",
        )
        val basic = DikcizAppFeatureExtractor.basicSignals(engine)
        assertEquals(
            setOf(DikcizAppCapability.GAME_ENGINE),
            basic.manifestFlags.capabilities,
        )
        assertEquals(
            "com.unity3d.player.UnityPlayerActivity",
            basic.mainActivityClass,
        )
        // GAMES_APP_ID meta-data key + health permission.
        installPackage(
            "com.example.arcade",
            permissions = arrayOf(
                "android.permission.health.READ_STEPS",
                "android.permission.REQUEST_INSTALL_PACKAGES",
            ),
            metaData = Bundle().apply {
                putString("com.google.android.gms.games.APP_ID", "x")
            },
        )
        // EPUB view + media session + car navigation + QS tile.
        installPackage("com.example.reader")
        val readerComponent = ComponentName(
            "com.example.reader", "com.example.reader.Main",
        )
        packages.addActivityIfNotPresent(readerComponent)
        packages.addIntentFilterForActivity(
            readerComponent,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addDataType("application/epub+zip")
            },
        )
        val service = ComponentName(
            "com.example.reader", "com.example.reader.Media",
        )
        packages.addServiceIfNotPresent(service)
        packages.addIntentFilterForService(
            service,
            IntentFilter("android.media.browse.MediaBrowserService"),
        )
        val car = ComponentName(
            "com.example.reader", "com.example.reader.Car",
        )
        packages.addServiceIfNotPresent(car)
        packages.addIntentFilterForService(
            car,
            IntentFilter("androidx.car.app.CarAppService").apply {
                addCategory("androidx.car.app.category.NAVIGATION")
            },
        )
        val extractor = DikcizAppFeatureExtractor(context)
        val arcade = offMain(extractor, launchable("com.example.arcade"))
        assertTrue(
            DikcizAppCapability.GAMES_APP_ID in
                arcade.manifestFlags.capabilities,
        )
        assertTrue(
            DikcizAppCapability.HEALTH_CONNECT in
                arcade.manifestFlags.capabilities,
        )
        assertTrue(
            "HEALTH_CONNECT" in arcade.manifestFlags.permissionBits,
        )
        assertTrue(
            "REQUEST_INSTALL_PACKAGES" in
                arcade.manifestFlags.permissionBits,
        )
        // No APK-view handler: install capability must not fire.
        assertTrue(
            DikcizAppCapability.INSTALL_PACKAGES !in
                arcade.manifestFlags.capabilities,
        )
        val reader = offMain(extractor, launchable("com.example.reader"))
        assertTrue(
            DikcizAppCapability.EPUB_VIEW in
                reader.manifestFlags.capabilities,
        )
        assertTrue(
            DikcizAppCapability.MEDIA_SESSION in
                reader.manifestFlags.capabilities,
        )
        assertTrue(
            DikcizAppCapability.CAR_NAVIGATION in
                reader.manifestFlags.capabilities,
        )
    }

    @Test
    fun missingPackageKeepsBasicSignals() {
        val extractor = DikcizAppFeatureExtractor(context)
        val signals = offMain(extractor, launchable("com.example.gone"))
        assertEquals("com.example.gone", signals.packageName)
        assertEquals(DikcizManifestFlags(), signals.manifestFlags)
    }

    @Test
    fun batchOf150ExtractsWithinBudget() {
        val apps = (0 until 150).map { index ->
            val pkg = "com.example.batch$index"
            installPackage(
                pkg,
                permissions = arrayOf("android.permission.CAMERA"),
            )
            launchable(pkg)
        }
        val extractor = DikcizAppFeatureExtractor(context)
        // Warm class loading on one package first.
        offMain(extractor, launchable("com.example.batch0"))
        val executor = Executors.newSingleThreadExecutor()
        try {
            val elapsedMs = executor.submit(
                Callable {
                    val start = System.nanoTime()
                    val result = extractor.extract(
                        apps, { emptyList() }, { true },
                    )
                    assertEquals(150, result.size)
                    (System.nanoTime() - start) / 1_000_000
                },
            ).get()
            assertTrue(
                "150-app batch took ${elapsedMs}ms > 200ms",
                elapsedMs <= 200,
            )
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun rereadsOnlyWhenTheVersionChanges() {
        install(1, "android.permission.CAMERA")
        val extractor = DikcizAppFeatureExtractor(context)
        fun bits() = offMain(extractor).manifestFlags.permissionBits
        assertEquals(setOf("CAMERA"), bits())
        install(1, "android.permission.NFC")
        assertEquals(setOf("CAMERA"), bits())
        install(2, "android.permission.NFC")
        assertEquals(setOf("NFC"), bits())
    }
}
