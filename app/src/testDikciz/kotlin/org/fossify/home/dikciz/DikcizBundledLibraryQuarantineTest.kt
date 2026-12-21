package org.fossify.home.dikciz

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P1-T2 Tier-0 quarantine: bundled library maintenance never
 * throws into config load; one corrupt/oversized package is
 * quarantined and recorded while healthy siblings stay listable.
 */
class DikcizBundledLibraryQuarantineTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Before
    fun clearReport() {
        LibraryQuarantineReport.clear()
    }

    private fun assets(): File = listOf(
        File("src/dikciz/assets"),
        File("app/src/dikciz/assets"),
    ).first { it.isDirectory }

    private fun environment(
        openAsset: (String) -> java.io.InputStream =
            { name -> File(assets(), name).inputStream() },
    ): HomeStorageEnvironment = HomeStorageEnvironment(
        sharedStorageRoot = temporary.newFolder("shared"),
        appPrivateFilesDir = temporary.newFolder("files"),
        hasSharedStorageAccess = { true },
        openAsset = openAsset,
    )

    @Test
    fun oversizedLibraryScriptDoesNotPreventLoadOrCreate() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.loadOrCreate()
        store.installBundledPackages()
        val script = File(store.widgetLibraryDirectory, "quick-apps/script.js")
        assertTrue(script.isFile)
        script.writeText("x".repeat(300_000))

        // Load path no longer runs library maintenance.
        store.loadOrCreate()
        // Maintenance quarantines the oversized package, never throws,
        // and leaves the on-disk copy untouched.
        store.installBundledPackages()
        assertTrue(
            LibraryQuarantineReport.snapshot()
                .any { it.packageID == "quick-apps" },
        )
        assertEquals(300_000L, script.length())
        assertTrue(
            store.htmlWidgetPackages().any { it.id == "frecency-apps" },
        )
    }

    @Test
    fun corruptManifestQuarantinesOnePackageSiblingsStayListable() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.loadOrCreate()
        store.installBundledPackages()
        File(store.widgetLibraryDirectory, "clock-alarm/widget.json")
            .writeText("{broken")

        store.installBundledPackages()
        assertTrue(
            LibraryQuarantineReport.snapshot()
                .any { it.packageID == "clock-alarm" },
        )
        val listed = store.htmlWidgetPackages().map { it.id }
        assertTrue("frecency-apps" in listed)
        assertTrue("clock-alarm" !in listed)
    }

    @Test
    fun truncatedStagingRecoveryQuarantinesAndLeavesStagingUntouched() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.loadOrCreate()
        store.installBundledPackages()
        val target = File(store.widgetLibraryDirectory, "weather")
        assertTrue(target.deleteRecursively())
        val staging = File(store.widgetLibraryDirectory, ".weather.staging")
        assertTrue(staging.mkdirs())
        File(staging, "index.html").writeText("<section>truncated")

        store.installBundledPackages()
        assertTrue(
            LibraryQuarantineReport.snapshot()
                .any { it.packageID == "weather" },
        )
        assertEquals(
            "<section>truncated",
            File(staging, "index.html").readText(),
        )
        assertTrue(
            store.htmlWidgetPackages().any { it.id == "frecency-apps" },
        )
    }

    @Test
    fun assetReadFailureQuarantinesOnlyThatPackage() {
        val environment = environment { name ->
            if (name.startsWith("widget-library/agenda/")) {
                throw IOException("simulated asset failure")
            }
            File(assets(), name).inputStream()
        }
        val store = HomeConfigStore(environment)
        store.loadOrCreate()
        store.installBundledPackages()
        assertTrue(
            LibraryQuarantineReport.snapshot()
                .any { it.packageID == "agenda" },
        )
        assertTrue(
            store.htmlWidgetPackages().any { it.id == "frecency-apps" },
        )
    }
}
