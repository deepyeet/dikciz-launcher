package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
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
    ): DikcizAppClassifierSignals {
        val executor = Executors.newSingleThreadExecutor()
        return try {
            executor.submit(
                Callable {
                    extractor.extract(
                        listOf(app), { listOf("work line") }, { false },
                    )
                },
            ).get().getValue(app.serializedTargetKey)
        } finally {
            executor.shutdown()
        }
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
            listOf(app), { emptyList() }, { false },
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
