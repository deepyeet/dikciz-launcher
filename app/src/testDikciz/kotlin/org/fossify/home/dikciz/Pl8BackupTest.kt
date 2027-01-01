package org.fossify.home.dikciz

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import java.io.File
import java.time.Duration
import java.util.Base64
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** PL-8 8.5: what a backup holds, the screens that make and restore one, and the list and reminder. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [Pl8QuietFileObserver::class])
class Pl8BackupTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var device: Pl8Device
    private val context: Context get() = device.application

    @Before
    fun setUp() {
        device = Pl8Device()
        device.newInstall()
    }

    @After
    fun tearDown() {
        DikcizBackupScreens.restoring = false
        DikcizBackupScreens.saving = null
        device.close()
    }

    // --- what is in a backup --------------------------------------

    @Test
    fun aBackupHoldsOnlyWhatIsAllowedAndNoSecretOrInstallState() {
        seedHome()
        val home = File(context.filesDir, "home")
        // Owner files the archive does not know, and every private store: each carries the marker.
        listOf(
            File(home, "notes-to-self.txt"),
            File(home, "control/remote-auth.json"),
            File(home, "logs/launcher.log"),
            File(home, "backups/old.dikciz-backup"),
            File(context.filesDir, "control/remote-auth.json"),
            File(context.filesDir, "control/privileged.json"),
            File(context.filesDir, "control/tasker-proxy.json"),
            File(context.filesDir, "control/ports.json"),
            File(context.filesDir, "tsnet/tailscaled.state"),
            File(context.filesDir, "logs/private.log"),
            File(context.filesDir, "query-prior-v1.json"),
            File(context.filesDir, DikcizBackupIndex.FILE_NAME),
            File(context.filesDir, "last-good-snapshot.json"),
            File(context.filesDir, "undo-journal/entry.json"),
            File(context.filesDir, "share-inbox/shared.txt"),
        ).forEach { file ->
            file.parentFile?.mkdirs()
            file.writeText("""{"token":"$MARKER"}""")
        }
        DikcizInstallState.setPowerOn(context, true)
        DikcizWalkthroughStore.preferences(context).edit()
            .putLong("homeSince", FIRST_RUN_TIME)
            .putString("lookTheme", MARKER)
            .commit()
        // A first-run time written into the configuration itself, under a key the loader keeps.
        val config = File(home, "config.json")
        config.writeText(
            JSONObject(config.readText())
                .put("myExtras", JSONObject().put("firstRunAt", FIRST_RUN_TIME).put("kept", "yes"))
                .toString(),
        )

        for (preset in listOf("full", "share")) {
            val payload = payload(create(preset))
            assertEquals(
                preset,
                setOf(
                    "version", "createdAt", "archiveUuid", "source", "preset", "includesHistory",
                    "configuration", "files", "history", "searchDocuments", "reEnrolmentManifest", "omitted",
                ),
                payload.keys().asSequence().toSet(),
            )
            val texts = mutableListOf(payload.toString())
            val files = payload.getJSONArray("files")
            val paths = objects(files).map { it.getString("path") }
            paths.forEach { path ->
                assertTrue(
                    "$preset: $path",
                    path in DikcizBackupV3.ROOT_FILES || path.substringBefore('/') in DikcizBackupV3.ROOTS,
                )
            }
            assertTrue("$preset carries the home", "config.json" in paths)
            objects(files).forEach { texts += decoded(it) }
            objects(payload.getJSONArray("history")).forEach { row ->
                assertTrue(row.getString("name"), row.getString("name") in DikcizBackupV3.HISTORY_FILES)
                texts += decoded(row)
            }
            objects(payload.getJSONArray("reEnrolmentManifest")).forEach { row ->
                assertEquals(setOf("id", "count"), row.keys().asSequence().toSet())
                assertTrue(row.getString("id") in DikcizBackupManifest.FIXED_IDS)
            }
            val everything = texts.joinToString("\n")
            listOf(
                MARKER, FIRST_RUN_TIME.toString(), "firstRunAt", "powerMode", "storagePlace", "homeSince",
                "lastBackupAt", "frecency_install_state",
            ).forEach { forbidden ->
                assertFalse("$preset holds $forbidden", everything.contains(forbidden))
            }
        }
    }

    @Test
    fun theBackgroundPictureSurvivesARestore() {
        seedHome()
        val store = HomeConfigStore(context)
        val picture = File(store.wallpaperDirectory, "lake.png")
        picture.parentFile?.mkdirs()
        val bytes = ByteArray(2048) { (it % 251).toByte() }
        picture.writeBytes(bytes)
        save(store) { it.copy(launcherBackground = DikcizLauncherBackground("#203040", "lake.png")) }
        val archive = create("full")

        picture.delete()
        save(store) { it.copy(launcherBackground = DikcizLauncherBackground("#000000", null)) }
        restore(archive)

        assertArrayEquals(bytes, picture.readBytes())
        val restored = HomeConfigStore(context).loadOrCreate().launcherBackground
        assertEquals(DikcizLauncherBackground("#203040", "lake.png"), restored)
    }

    @Test
    fun aRestoreOnAnExistingInstallChangesNeitherInstallStateNorIntroduction() {
        seedHome()
        val archive = create("full")
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
        DikcizInstallState.setPowerOn(context, true)
        val introduction = DikcizWalkthroughStore.preferences(context).all
        val install = DikcizInstallState.preferences(context).all

        restore(archive)

        assertEquals(introduction, DikcizWalkthroughStore.preferences(context).all)
        assertEquals(install, DikcizInstallState.preferences(context).all)
    }

    @Test
    fun appsAreTheOnesTheHomePlacesPinsOrHosts() {
        val configuration = JSONObject(
            """{"launcher":{"home":{"pages":[{"widgets":[
                {"type":"app","component":"com.example.notes/.Main"},
                {"type":"group","components":["com.example.maps/.Main","com.example.notes/.Other"]},
                {"type":"provider","provider":"com.example.clock/.Widget"},
                {"type":"shortcut","packageName":"com.example.mail"}]}]},
              "frecency":{"pins":["com.example.radio/.Main"]},
              "self":{"component":"eu.psyb0t.dikciz.launcher/.Home"}}}""",
        )
        assertEquals(
            listOf("clock", "mail", "maps", "notes", "radio").map { "com.example.$it" },
            DikcizBackupContents.appsIn(configuration).sorted(),
        )
    }

    // --- the list and the reminder --------------------------------

    @Test
    fun theListShowsWhatAKeptArchiveHoldsAndTheFileDateForAnUnknownOne() {
        seedHome()
        val made = create("share")
        val old = File(made.parentFile, "0f0f0f0f.dikciz-backup")
        made.copyTo(old)
        assertTrue(old.setLastModified(OLD_FILE_TIME))

        val listed = DikcizBackupIndex.archives(context.filesDir, made.parentFile!!)

        assertEquals(listOf(made.name, old.name), listed.map { it.file.name })
        assertEquals("share", listed[0].details?.preset)
        assertNull("an archive never opened here is sealed", listed[1].details)
        assertEquals(OLD_FILE_TIME, listed[1].date)

        // Opening it with its password tells the list what is inside, including the date it was made.
        val preview = DikcizBackups.previewOwnerPick(context, old.readBytes(), PASSPHRASE.toCharArray())
        DikcizBackups.noteOpened(context, old, preview)
        val opened = DikcizBackupIndex.archives(context.filesDir, made.parentFile!!).single { it.file == old }
        assertEquals(listed[0].details?.madeAt, opened.date)
        assertEquals(1, opened.details?.pages)
    }

    @Test
    fun theReminderStartsAtThirtyDaysAndOnlyInTheBackupGroup() {
        seedHome()
        assertNull(DikcizBackupIndex.daysSinceLastBackup(context.filesDir, null, 0))
        create("full")
        val made = System.currentTimeMillis()
        assertEquals(29L, DikcizBackupIndex.daysSinceLastBackup(context.filesDir, null, made + days(29) + 1000))
        age(days(29))
        assertFalse(backupGroupText().contains("Last backup"))
        age(days(31))
        assertTrue(backupGroupText(), backupGroupText().contains("Last backup 31 days ago"))
    }

    // --- the screens ----------------------------------------------

    @Test
    fun aKeptCopyIsNamedByItsDateNotByItsFileName() {
        seedHome()
        val made = create("full")
        val date = DikcizBackupIndex.archives(context.filesDir, made.parentFile!!).single().date
        val activity = home()
        activity.showBackupPage()
        device.idle()
        tap(activity, "backups:list:0")
        tap(activity, "backups:preview")

        assertEquals(
            context.getString(R.string.dikciz_restore_chosen, DikcizBackupContents.date(date)),
            text(activity, "backups:summary"),
        )
    }

    @Test
    fun theRemovedPathIdNamesTheButtonThatChoosesTheFile() {
        val activity = home()
        val archive = create("full")
        activity.showBackupPage()
        device.idle()
        assertSame(activity.automationViews["backups:choose"], activity.automationViews["backups:path"])
        tap(activity, "backups:path")
        val pick = Shadows.shadowOf(activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, pick.intent.action)

        // The page that asks for the password has it too: there it chooses another file.
        activity.onBackupResult(pick.requestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(archive)))
        device.idle()
        assertTrue(activity.automationViews.containsKey("backups:passphrase"))
        assertSame(activity.automationViews["backups:choose"], activity.automationViews["backups:path"])
        tap(activity, "backups:path")
        assertEquals(
            Intent.ACTION_OPEN_DOCUMENT,
            Shadows.shadowOf(activity).nextStartedActivityForResult.intent.action,
        )
    }

    @Test
    fun aBackupNeedsTheSamePasswordTwiceAndAndroidSavesItUnderItsDate() {
        val activity = home()
        activity.showBackupPage()
        device.idle()
        tap(activity, "backups:new")
        assertTrue(texts(activity).contains("Nobody can recover this password"))

        field(activity, "backups:passphrase").setText("short")
        tap(activity, "backups:create")
        assertEquals(context.getString(R.string.dikciz_backups_password_short), text(activity, "backups:status"))
        field(activity, "backups:passphrase").setText(PASSPHRASE)
        field(activity, "backups:passphrase-again").setText("$PASSPHRASE!")
        tap(activity, "backups:create")
        assertEquals(context.getString(R.string.dikciz_backups_password_differs), text(activity, "backups:status"))

        field(activity, "backups:passphrase-again").setText(PASSPHRASE)
        tap(activity, "backups:create")
        await { activity.automationViews.containsKey("backups:share") }

        val save = Shadows.shadowOf(activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, save.intent.action)
        val name = save.intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty()
        assertTrue(name, Regex("""Frecency \d{4}-\d{2}-\d{2}\.frecency-backup""").matches(name))

        val target = temporary.newFile(name)
        val kept = DikcizBackupScreens.saving!!
        activity.onBackupResult(save.requestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(target)))
        await { target.length() == kept.length() }
        assertArrayEquals(kept.readBytes(), target.readBytes())

        tap(activity, "backups:share")
        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        @Suppress("DEPRECATION")
        val shared = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", shared.scheme)
        assertEquals("${context.packageName}.sharefiles", shared.authority)
        assertTrue(shared.toString(), shared.lastPathSegment.orEmpty().endsWith(name))
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun aShownPasswordStaysOutOfAutomationSnapshots() {
        val activity = home()
        activity.showBackupPage()
        device.idle()
        tap(activity, "backups:new")
        val field = field(activity, "backups:passphrase")
        assertTrue(isSecretField(field))
        tap(activity, "backups:show")
        assertEquals(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            field.inputType,
        )
        assertTrue(isSecretField(field))
        field.setText(PASSPHRASE)
        assertFalse(activity.automationNodes().toString().contains(PASSPHRASE))
    }

    @Test
    fun restoreAsksForTheFileFirstKeepsItOnAWrongPasswordAndShowsTheContents() {
        val activity = home()
        val archive = create("full").copyTo(temporary.newFile("elsewhere.frecency-backup"), overwrite = true)
        activity.showBackupPage()
        device.idle()
        tap(activity, "backups:choose")
        val pick = Shadows.shadowOf(activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, pick.intent.action)
        activity.onBackupResult(pick.requestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(archive)))
        device.idle()

        field(activity, "backups:passphrase").setText("not the passphrase")
        tap(activity, "backups:preview")
        await { text(activity, "backups:status") == "Wrong password or damaged backup" }
        assertTrue(text(activity, "backups:summary").contains("elsewhere"))

        field(activity, "backups:passphrase").setText(PASSPHRASE)
        tap(activity, "backups:preview")
        await { activity.automationViews.containsKey("backups:confirm") }
        val contents = texts(activity)
        assertTrue(contents, contents.contains("Made on "))
        assertTrue(contents, contents.contains("1 page"))
        assertTrue(contents, contents.contains("What restoring does"))
        assertTrue(contents, contents.contains("Missing on this phone"))
        assertEquals("Restore", text(activity, "backups:confirm"))

        tap(activity, "backups:confirm")
        // Leaving while it restores loses neither the outcome nor the list of what is left.
        activity.showBackupPage()
        device.idle()
        await { activity.automationViews.containsKey("backups:left") }
        assertTrue(activity.automationViews.getValue("backups:new").isEnabled)
        assertEquals(context.getString(R.string.dikciz_backup_restored), text(activity, "backups:status"))
        tap(activity, "backups:left")
        assertTrue(activity.automationViews.containsKey("backups:done"))
        // The restored files reload the home a few seconds later (seen on the emulator): the list stays.
        activity.renderConfiguration(refreshAssets = true)
        device.idle()
        assertTrue(activity.activeDialog?.isShowing == true)
        assertTrue(activity.automationViews.containsKey("backups:done"))
        assertTrue(activity.automationViews.containsKey("backups:checklist:" + DikcizBackupContents.TASK_ACCESS))
        tap(activity, "backups:checklist:" + DikcizBackupContents.TASK_ACCESS)
        assertEquals(
            DikcizDeviceAccessActivity::class.java.name,
            Shadows.shadowOf(activity).nextStartedActivity.component?.className,
        )
    }

    @Test
    fun theContentsNameAppsThisPhoneDoesNotHave() {
        val preview = JSONObject()
            .put("preset", "full")
            .put("apps", JSONArray(listOf(context.packageName, "com.example.gone")))
        assertEquals(listOf("com.example.gone"), DikcizBackupContents.missingApps(context, preview))
        val missing = DikcizBackupContents.sections(context, preview).last().lines.joinToString("\n")
        assertTrue(missing, missing.contains("com.example.gone"))
    }

    @Test
    fun theChecklistSendsEachItemToItsPlace() {
        val result = JSONObject().put("reconnectWidgets", 2).put(
            "checklist",
            DikcizBackupManifest.checklist(DikcizBackupManifest.FIXED_IDS.map { DikcizBackupManifest.Entry(it, 1) }),
        )
        val tasks = DikcizBackupContents.tasks(context, result, homeAppHeld = false)
        DikcizBackupManifest.FIXED_IDS.forEach { id ->
            val task = tasks.single { it.id == id }
            assertNotNull(id, task.screen)
            task.row?.let { assertNotNull("$id: $it", SettingsRegistry.byId(it)) }
        }
        assertEquals(
            listOf("reconnect", "access", "homeApp"),
            tasks.takeLast(3).map { it.id },
        )
    }

    @Test
    fun aCrossPackageRestoreGetsTheMoveChecklistWithHomeLast() {
        val other = if (context.packageName == FrecencyPackages.FUTURE_DEBUG) {
            FrecencyPackages.CURRENT_DEBUG
        } else {
            FrecencyPackages.FUTURE_DEBUG
        }
        assertTrue(DikcizBackupContents.isMove(context, other))
        assertFalse(DikcizBackupContents.isMove(context, context.packageName))
        assertFalse(DikcizBackupContents.isMove(context, "com.example.other"))
        assertFalse(DikcizBackupContents.isMove(context, null))
        val result = JSONObject().put("sourcePackage", other)
        val tasks = DikcizBackupContents.tasks(context, result, homeAppHeld = false)
        assertEquals(
            listOf(
                "access",
                DikcizBackupContents.TASK_MOVE_PRIVATE,
                DikcizBackupContents.TASK_MOVE_TAILSCALE,
                DikcizBackupContents.TASK_MOVE_KEEP_OLD,
                "homeApp",
            ),
            tasks.map { it.id },
        )
        assertTrue(tasks.last().label.contains("last"))
        val preview = JSONObject().put("preset", "full").put("sourcePackage", other)
        val lines = DikcizBackupContents.sections(context, preview)
            .flatMap { it.lines }.joinToString("\n")
        assertTrue(lines, lines.contains("seven days"))
        // Same-package restore: no move guidance.
        val same = DikcizBackupContents.tasks(
            context,
            JSONObject().put("sourcePackage", context.packageName),
            homeAppHeld = false,
        )
        assertEquals(listOf("access", "homeApp"), same.map { it.id })
    }

    // --- helpers --------------------------------------------------

    private fun seedHome() = HomeConfigStore(context).writeFreshStarterIfAbsent()

    private fun home(): DikcizHomeActivity {
        seedHome()
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
        return device.relaunch()
    }

    private fun save(store: HomeConfigStore, change: (HomeConfiguration) -> HomeConfiguration) = store.save(
        change(store.loadOrCreate()),
        DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
    )

    private fun create(preset: String): File = File(
        DikcizBackups.execute(
            context,
            DikcizBackups.TYPE_CREATE,
            JSONObject().put("passphrase", PASSPHRASE).put("preset", preset),
        ).getString("path"),
    )

    private fun restore(archive: File) {
        val preview = DikcizBackups.previewOwnerPick(context, archive.readBytes(), PASSPHRASE.toCharArray())
        DikcizBackups.execute(
            context,
            DikcizBackups.TYPE_RESTORE,
            JSONObject()
                .put("previewId", preview.getString("previewId"))
                .put("sha256", preview.getString("sha256"))
                .put("confirm", true),
        )
    }

    private fun payload(archive: File) = JSONObject(
        DikcizBackupCodec.decrypt(archive.readBytes(), PASSPHRASE.toCharArray()).toString(Charsets.UTF_8),
    )

    private fun objects(array: JSONArray) = (0 until array.length()).map(array::getJSONObject)

    private fun decoded(row: JSONObject) = Base64.getDecoder().decode(row.getString("data")).toString(Charsets.UTF_8)

    private fun days(count: Int) = Duration.ofDays(count.toLong()).toMillis()

    private fun age(milliseconds: Long) {
        val index = File(context.filesDir, DikcizBackupIndex.FILE_NAME)
        index.writeText(
            JSONObject(index.readText()).put("lastBackupAt", System.currentTimeMillis() - milliseconds - 1000)
                .toString(),
        )
    }

    private fun backupGroupText(): String {
        val activity = home()
        activity.openSettingsHost(SettingsScreenId.BACKUP)
        device.idle()
        fun walk(view: View): List<View> = listOf(view) +
            ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } }
                ?: emptyList())
        return walk(activity.window.decorView).filterIsInstance<TextView>().joinToString("\n") { it.text }
    }

    private fun tap(activity: DikcizHomeActivity, id: String) {
        activity.automationViews.getValue(id).performClick()
        device.idle()
    }

    private fun field(activity: DikcizHomeActivity, id: String) = activity.automationViews.getValue(id) as EditText

    private fun text(activity: DikcizHomeActivity, id: String) =
        (activity.automationViews.getValue(id) as TextView).text.toString()

    private fun texts(activity: DikcizHomeActivity): String {
        fun walk(view: View): List<View> = listOf(view) +
            ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } }
                ?: emptyList())
        return walk(activity.activeDialog!!.window!!.decorView)
            .filterIsInstance<TextView>().joinToString("\n") { it.text }
    }

    private fun await(done: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos()
        while (true) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (done() || System.nanoTime() > deadline) break
            Thread.sleep(20)
        }
        assertTrue("condition reached", done())
    }

    private companion object {
        const val PASSPHRASE = "correct horse battery"
        const val MARKER = "SECRET-MARKER-7f3a"
        const val FIRST_RUN_TIME = 1234567890123L
        const val OLD_FILE_TIME = 946_684_800_000L
    }
}
