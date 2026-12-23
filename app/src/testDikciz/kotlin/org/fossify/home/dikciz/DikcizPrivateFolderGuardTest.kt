package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P3b-S1 (BK-5): raw file tools cannot reach the whole private
 * app folder — every store by direct path, through `..`,
 * through a symlink, through both folder spellings and another
 * user number — while `/sdcard/Frecency` works as before. No
 * exceptions: step 0 found no guide, tool text or test using
 * file tools on logs/share-inbox/tasker-exports/share-outbox.
 */
class DikcizPrivateFolderGuardTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var dataDir: File
    private lateinit var sharedDir: File

    private val packageName = "eu.psyb0t.dikciz.launcher"

    @Before
    fun setUp() {
        dataDir = temporary.newFolder("data-user-0", packageName)
        sharedDir = temporary.newFolder("sdcard", "Frecency")
        // Representative private stores from P3B-D0 / WINDOW
        // §2.2, including the four candidate exceptions.
        listOf(
            "files/control/bridges.json",
            "files/control/remote-auth.json",
            "files/frecency-events.json",
            "files/home/config.json",
            "files/logs/2026-12-24.log",
            "files/share-inbox/item",
            "files/share-outbox/item",
            "files/tasker-exports/export.xml",
            "files/state-snapshots/snap.json",
            "files/undo-journal/entry.json",
            "databases/local-search.db",
            "shared_prefs/frecency_group_order.xml",
            "cache/blob",
        ).forEach { relative ->
            val file = File(dataDir, relative)
            file.parentFile?.mkdirs()
            file.writeText("x")
        }
        File(sharedDir, "config.json").writeText("{}")
        File(sharedDir, "logs").mkdirs()
        DikcizFileCommands.installPrivateGuardForTest(
            dataDir,
            packageName,
        )
    }

    @After
    fun tearDown() {
        DikcizFileCommands.installProtectedRootsForTest(emptyList())
    }

    private fun denied(file: File) =
        DikcizFileCommands.isProtectedPath(file) &&
            DikcizFileCommands.isCredentialPath(file)

    @Test
    fun everyPrivateStoreDeniedByDirectPath() {
        val paths = listOf(
            "",
            "files",
            "files/control",
            "files/control/bridges.json",
            "files/control/remote-auth.json",
            "files/frecency-events.json",
            "files/home",
            "files/home/config.json",
            "files/logs/2026-12-24.log",
            "files/share-inbox/item",
            "files/share-outbox/item",
            "files/tasker-exports/export.xml",
            "files/state-snapshots/snap.json",
            "files/undo-journal/entry.json",
            "databases",
            "databases/local-search.db",
            "shared_prefs/frecency_group_order.xml",
            "cache/blob",
            // A store that does not exist yet is denied too:
            // the folder is closed, not a list of names.
            "files/future-store.json",
            "files/future-dir/deep/file",
        )
        for (relative in paths) {
            val file = if (relative.isEmpty()) {
                dataDir
            } else {
                File(dataDir, relative)
            }
            assertTrue("path=$relative", denied(file))
        }
    }

    @Test
    fun dotDotTraversalDenied() {
        val viaShared = File(
            sharedDir,
            "../../data-user-0/$packageName/files/control/bridges.json",
        )
        assertTrue(denied(viaShared))
        val viaFiles = File(
            dataDir,
            "files/logs/../control/remote-auth.json",
        )
        assertTrue(denied(viaFiles))
    }

    @Test
    fun symlinkIntoPrivateFolderDenied() {
        val fileLink = File(sharedDir, "innocent.json")
        Files.createSymbolicLink(
            fileLink.toPath(),
            File(dataDir, "files/control/bridges.json").toPath(),
        )
        assertTrue(denied(fileLink))

        val dirLink = File(sharedDir, "innocent-dir")
        Files.createSymbolicLink(dirLink.toPath(), dataDir.toPath())
        assertTrue(denied(File(dirLink, "files/frecency-events.json")))
        assertTrue(
            DikcizFileCommands.containsProtectedPath(dirLink),
        )
    }

    @Test
    fun bothSpellingsAndOtherUserNumbersDenied() {
        val spellings = listOf(
            "/data/data/$packageName",
            "/data/data/$packageName/files/control/bridges.json",
            "/data/user/0/$packageName/files/control/bridges.json",
            "/data/user/10/$packageName/files/control/bridges.json",
            "/data/user/10/$packageName/databases/local-search.db",
            "/data/user_de/0/$packageName/shared_prefs/x.xml",
            "/data/user_de/10/$packageName/files/home/config.json",
            "/data/user/10/$packageName/../$packageName/files/x",
        )
        for (path in spellings) {
            assertTrue("path=$path", denied(File(path)))
        }
    }

    @Test
    fun sharedTreeWorksAsBefore() {
        assertFalse(denied(File(sharedDir, "config.json")))
        assertFalse(denied(File(sharedDir, "logs")))
        assertFalse(denied(File("/sdcard/Frecency/config.json")))
        assertFalse(denied(File("/sdcard/Frecency/logs/x.log")))
        assertFalse(
            DikcizFileCommands.containsProtectedPath(sharedDir),
        )
        // A sibling whose name merely starts with the package
        // name is not inside the private folder.
        val sibling = File(
            dataDir.parentFile,
            "$packageName-backup/files/control/bridges.json",
        )
        assertFalse(denied(sibling))
    }

    @Test
    fun ancestorsContainProtectedPath() {
        assertTrue(
            DikcizFileCommands.containsProtectedPath(
                dataDir.parentFile,
            ),
        )
        for (path in listOf(
            "/data",
            "/data/data",
            "/data/user",
            "/data/user/0",
            "/data/user/10",
            "/data/user_de/10",
        )) {
            assertTrue(
                "path=$path",
                DikcizFileCommands.containsProtectedPath(File(path)),
            )
        }
        assertFalse(
            DikcizFileCommands.containsProtectedPath(
                File("/sdcard"),
            ),
        )
        assertFalse(
            DikcizFileCommands.containsProtectedPath(
                File("/storage/emulated/0"),
            ),
        )
    }

    @Test
    fun fileCommandEntryPointDeniesPrivatePaths() {
        val request = JSONObject().put(
            DikcizFileCommands.KEY_PATH,
            File(dataDir, "files/control/bridges.json").path,
        )
        try {
            DikcizFileCommands.file(request)
            fail("private path must be denied at the entry point")
        // detekt: expected refusal is the assertion
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                DikcizFileCommands.ERROR_ACCESS_DENIED,
                expected.code,
            )
        }
        val sharedRequest = JSONObject().put(
            DikcizFileCommands.KEY_PATH,
            File(sharedDir, "config.json").path,
        )
        assertEquals(
            File(sharedDir, "config.json").canonicalFile,
            DikcizFileCommands.file(sharedRequest),
        )
    }

    @Test
    fun unattachedFallbackFailsClosed() {
        DikcizFileCommands.installProtectedRootsForTest(emptyList())
        for (path in listOf(
            "/data/data/$packageName/files/x.json",
            "/data/user/0/$packageName/files/x.json",
            "/data/user/10/com.example.other/files/x.json",
            "/tmp/whatever/files/control/bridges.json",
            "/tmp/whatever/files/state-snapshots/snap.json",
        )) {
            assertTrue(
                "path=$path",
                DikcizFileCommands.isProtectedPath(File(path)),
            )
        }
        assertFalse(
            DikcizFileCommands.isProtectedPath(
                File("/sdcard/Frecency/config.json"),
            ),
        )
    }
}
