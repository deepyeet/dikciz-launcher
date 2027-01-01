package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P1-T1: backup P0-1/P0-2 regression suite, pure JVM via the
 * P1-T0 [HomeStorageEnvironment] seam.
 *
 * P0-1 mechanism: preview staged the tree under `root/Dikciz`,
 * the staged store renamed it to `root/Frecency` while
 * validating, and restore copied from the hardcoded
 * `root/Dikciz` — which no longer existed — after deleting the
 * live tree, silently wiping home back to the starter.
 */
class DikcizBackupsRoundTripTest {
    @get:Rule
    val temporary = TemporaryFolder()

    // C1: a context-free backup states its source package
    // explicitly; production fails rather than guessing one.
    @org.junit.Before
    fun stateSourcePackage() {
        DikcizBackupRestore.sourcePackageOverride =
            FrecencyPackages.CURRENT
    }

    @org.junit.After
    fun clearSourcePackage() {
        DikcizBackupRestore.sourcePackageOverride = null
    }

    private fun environment(): HomeStorageEnvironment {
        val assets = listOf(
            File("src/dikciz/assets"),
            File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        return HomeStorageEnvironment(
            sharedStorageRoot = temporary.newFolder("shared"),
            appPrivateFilesDir = temporary.newFolder("files"),
            hasSharedStorageAccess = { true },
            openAsset = { name -> File(assets, name).inputStream() },
        )
    }

    /**
     * PL-8: a new install keeps its home in private storage, which Android reaches through a link
     * (/data/user/0 -> /data/data). Found on the emulator: every backup there failed as "symbolic links".
     */
    @Test
    fun aPrivateHomeReachedThroughALinkBacksUpAndRestores() {
        val environment = linkedPrivateEnvironment()
        val store = seedCustomHome(environment)

        val archive = createBackup(environment)
        val staged = preview(environment, archive.getString("path"))
        File(store.themeDirectory, "custom.txt").writeText("changed")
        restore(environment, staged)

        assertEquals("custom-theme", File(store.themeDirectory, "custom.txt").readText())
    }

    @Test
    fun aLinkInsideTheHomeIsStillRefused() {
        val environment = linkedPrivateEnvironment()
        val store = seedCustomHome(environment)
        val outside = temporary.newFile("outside.txt").apply { writeText("not part of the home") }
        Files.createSymbolicLink(File(store.themeDirectory, "leak.txt").toPath(), outside.toPath())

        try {
            createBackup(environment)
            fail("a link inside the home must not be archived")
        } catch (exception: DikcizAutomationRequestException) {
            assertTrue(exception.message.orEmpty(), exception.message.orEmpty().contains("symbolic links"))
        }
    }

    private fun linkedPrivateEnvironment(): HomeStorageEnvironment {
        val real = temporary.newFolder("data-data")
        val link = File(temporary.root, "data-user-0")
        Files.createSymbolicLink(link.toPath(), real.toPath())
        val assets = listOf(File("src/dikciz/assets"), File("app/src/dikciz/assets")).first { it.isDirectory }
        return HomeStorageEnvironment(
            sharedStorageRoot = link,
            appPrivateFilesDir = link,
            hasSharedStorageAccess = { true },
            openAsset = { name -> File(assets, name).inputStream() },
            privateHomeName = DikcizInstallState.PRIVATE_HOME_DIRECTORY,
        )
    }

    private fun seedCustomHome(environment: HomeStorageEnvironment): HomeConfigStore {
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        val custom = starter.copy(
            pages = starter.pages + HomePage(
                id = "custom",
                title = "Custom Page",
                position = PagePosition(column = 1, row = 0),
                widgets = emptyList(),
            ),
        )
        store.save(
            custom,
            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
        )
        File(store.themeDirectory, "custom.txt").writeText("custom-theme")
        return store
    }

    private fun createBackup(environment: HomeStorageEnvironment): JSONObject =
        DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_CREATE,
            JSONObject().put("passphrase", PASSPHRASE),
        )

    private fun preview(
        environment: HomeStorageEnvironment,
        path: String,
        passphrase: String = PASSPHRASE,
    ): JSONObject = DikcizBackups.execute(
        environment,
        DikcizBackups.TYPE_PREVIEW,
        JSONObject().put("path", path).put("passphrase", passphrase),
    )

    private fun restore(
        environment: HomeStorageEnvironment,
        preview: JSONObject,
    ): JSONObject = DikcizBackups.execute(
        environment,
        DikcizBackups.TYPE_RESTORE,
        JSONObject()
            .put("previewId", preview.getString("previewId"))
            .put("sha256", preview.getString("sha256"))
            .put("confirm", true),
    )

    @Test
    fun restoreOntoModifiedTreePreservesCustomPagesAndAssets() {
        val environment = environment()
        val store = seedCustomHome(environment)
        val backup = createBackup(environment)

        // Diverge the live tree from the backup.
        val diverged = store.loadOrCreate().copy(
            pages = store.loadOrCreate().pages.filter { it.id != "custom" },
        )
        store.save(
            diverged,
            DikcizUndoContext.system("testDiverge", skipJournalReason = "test"),
        )
        assertTrue(File(store.themeDirectory, "custom.txt").delete())

        val preview = preview(environment, backup.getString("path"))
        // P0-2: preview metadata has no "scripts" key; the phone UI
        // must never require one.
        assertFalse(preview.has("scripts"))
        assertEquals(2, preview.getInt("pages"))

        val restored = restore(environment, preview)
        assertEquals("restored", restored.getString("state"))
        val configuration = HomeConfigStore(environment).loadOrCreate()
        assertTrue(configuration.pages.any { it.id == "custom" })
        assertEquals(
            "custom-theme",
            File(store.themeDirectory, "custom.txt").readText(),
        )
    }

    @Test
    fun restoreFailsClosedWhenStagedSourceIsMissing() {
        val environment = environment()
        val store = seedCustomHome(environment)
        val backup = createBackup(environment)
        val preview = preview(environment, backup.getString("path"))
        val stage = File(
            environment.appPrivateFilesDir,
            "backup-work/previews/" + preview.getString("previewId"),
        )
        assertTrue(File(stage, "root").deleteRecursively())

        try {
            restore(environment, preview)
            fail("restore must fail closed without a staged source")
        // detekt: expected rejection asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("backup_preview_missing", expected.code)
        }
        // Live home untouched.
        assertTrue(store.loadOrCreate().pages.any { it.id == "custom" })
    }

    @Test
    fun wrongPassphraseAndBitFlipAreRejected() {
        val environment = environment()
        seedCustomHome(environment)
        val backup = createBackup(environment)
        try {
            preview(environment, backup.getString("path"), "wrong-passphrase-123")
            fail("wrong passphrase must be rejected")
        // detekt: expected rejection asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("backup_decryption_failed", expected.code)
        }
        val damaged = File(backup.getString("path")).readBytes()
        damaged[damaged.lastIndex] = (damaged[damaged.lastIndex].toInt() xor 1).toByte()
        val damagedFile = temporary.newFile("damaged.dikciz-backup")
        damagedFile.writeBytes(damaged)
        try {
            preview(environment, damagedFile.absolutePath)
            fail("bit-flipped archive must be rejected")
        // detekt: expected rejection asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("backup_decryption_failed", expected.code)
        }
    }

    @Test
    fun expiredPreviewIsRejected() {
        val environment = environment()
        seedCustomHome(environment)
        val backup = createBackup(environment)
        val preview = preview(environment, backup.getString("path"))
        val metadataFile = File(
            environment.appPrivateFilesDir,
            "backup-work/previews/" + preview.getString("previewId") +
                "/preview.json",
        )
        val metadata = JSONObject(metadataFile.readText())
        metadata.put("createdAt", System.currentTimeMillis() - 901_000L)
        metadataFile.writeText(metadata.toString())
        try {
            restore(environment, preview)
            fail("expired preview must be rejected")
        // detekt: expected rejection asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("backup_preview_expired", expected.code)
        }
    }

    /**
     * Review B2: crash-orphaned atomic-write temps anywhere in
     * the tree are excluded from the archive and never restored
     * back. Review B1: restore itself is refused while the
     * last-good fallback is active.
     */
    @Test
    fun orphanedTempsNeverEnterOrLeaveBackup() {
        val environment = environment()
        val store = seedCustomHome(environment)
        val orphans = listOf(
            File(store.themeDirectory, "custom.txt.tmp-123456789"),
            File(
                store.configurationDirectory,
                "pages/custom/page.json.tmp-" +
                    "123e4567-e89b-12d3-a456-426614174000",
            ),
            File(
                store.widgetLibraryDirectory,
                "quick-apps/script.js.tmp-42",
            ),
        )
        orphans.forEach { orphan ->
            orphan.parentFile?.mkdirs()
            orphan.writeText("partial")
        }
        val backup = createBackup(environment)
        val preview = preview(environment, backup.getString("path"))
        orphans.forEach { assertTrue(it.delete()) }

        DikcizLastGoodGuard.setActive(true)
        try {
            restore(environment, preview)
            fail("restore must be refused while last-good is active")
        // detekt: expected refusal asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("last_good_read_only", expected.code)
        } finally {
            DikcizLastGoodGuard.setActive(false)
        }

        val restored = restore(environment, preview)
        assertEquals("restored", restored.getString("state"))
        val restoredTemps = store.configurationDirectory
            .walkTopDown()
            .filter { DikcizAtomicFiles.isTemporaryFile(it) }
            .toList()
        assertEquals(emptyList<File>(), restoredTemps)
        assertEquals(
            "custom-theme",
            File(store.themeDirectory, "custom.txt").readText(),
        )
    }

    private companion object {
        const val PASSPHRASE = "example-passphrase-123"
    }
}
