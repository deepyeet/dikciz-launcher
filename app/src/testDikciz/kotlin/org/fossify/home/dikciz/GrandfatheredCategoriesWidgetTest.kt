package org.fossify.home.dikciz

import android.appwidget.AppWidgetManager
import java.io.File
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * NS-2 then DW-1: the Categories widget left the on-phone
 * picker (NS-2) and placed copies now migrate away on load
 * (DW-1): dropped, raw JSON archived to private storage,
 * `launcher.categories` never touched. A real backup taken
 * from a migrated home carries no widget; legacy v1/v2
 * payloads carrying one still parse (restore migration is
 * covered by CategoriesWidgetRemovalMigrationTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GrandfatheredCategoriesWidgetTest {

    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun pickerNoLongerOffersCategories() {
        val context = RuntimeEnvironment.getApplication()
        val catalogue = DikcizWidgetPickerCatalogue(
            context,
            AppWidgetManager.getInstance(context),
            DikcizLogger("test", temporary.newFolder("logs")),
        ) { emptyList() }

        val nativeTypes = catalogue
            .widgetPickerCategories(emptyList())
            .flatMap { it.entries }
            .filterIsInstance<NativeWidgetPickerEntry>()
            .map { it.type }

        assertTrue(nativeTypes.contains(NativeWidgetType.Html))
        assertTrue(
            nativeTypes.contains(NativeWidgetType.Suggestions),
        )
        assertFalse(
            "Categories must be grandfathered out of the picker",
            nativeTypes.contains(NativeWidgetType.Categories),
        )
    }

    @Test
    fun placedWidgetMigratesOnLoadAndKeepsCategories() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        val widget = CategoriesHomeWidget(
            id = "categories",
            title = "Categories",
            enabled = true,
            cell = DikcizGridRectangle(
                column = 0,
                row = 0,
                columnSpan = starter.nativeGrid.columns,
                rowSpan = starter.nativeGrid.rows,
            ),
            topCount = 3,
            showSearch = false,
        )
        val categories = DikcizCategoriesConfiguration(
            categories = listOf(
                DikcizAppCategory(
                    id = "travel",
                    title = "Travel",
                    components = listOf(
                        "com.example.maps/.MainActivity",
                    ),
                ),
            ),
            materialized = true,
        )
        val placed = starter.copy(
            pages = starter.pages + HomePage(
                id = "categories-page",
                title = "Categories",
                position = PagePosition(column = 5, row = 0),
                widgets = listOf(widget),
            ),
            categories = categories,
        )
        store.save(
            placed,
            DikcizUndoContext.system(
                "testPlace",
                skipJournalReason = "test",
            ),
        )

        val categoriesBefore = categoriesSubtree(environment)
        val loaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(
            loaded.pages.flatMap { it.widgets }
                .none { it is CategoriesHomeWidget },
        )
        assertEquals(categories, loaded.categories)
        assertEquals(
            "launcher.categories must be byte-identical " +
                "after migration",
            categoriesBefore,
            categoriesSubtree(environment),
        )
        val archived = File(
            environment.appPrivateFilesDir,
            "migrations/removed-categories-widgets",
        ).listFiles().orEmpty().filter { it.isFile }
        assertEquals(1, archived.size)
        assertEquals(
            3,
            JSONObject(archived.single().readText())
                .getInt("topCount"),
        )
    }

    /**
     * DW-1: backup create loads the live home first, so a
     * placed widget migrates before the backup is taken;
     * preview/restore then report zero migrated widgets and
     * the categories come back without the widget. Legacy
     * v1/v2 payloads built from the seeded config still
     * parse with the widget in them.
     */
    @Test
    fun realBackupAfterMigrationRestoresCategoriesWithoutWidget() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        val widget = CategoriesHomeWidget(
            id = "categories",
            title = "Categories",
            enabled = true,
            cell = DikcizGridRectangle(
                column = 0,
                row = 0,
                columnSpan = starter.nativeGrid.columns,
                rowSpan = starter.nativeGrid.rows,
            ),
            topCount = 3,
            showSearch = false,
        )
        val categories = DikcizCategoriesConfiguration(
            categories = listOf(
                DikcizAppCategory(
                    id = "travel",
                    title = "Travel",
                    components = listOf(
                        "com.example.maps/.MainActivity",
                    ),
                ),
            ),
            materialized = true,
        )
        store.save(
            starter.copy(
                pages = starter.pages + HomePage(
                    id = "categories-page",
                    title = "Categories",
                    position = PagePosition(column = 5, row = 0),
                    widgets = listOf(widget),
                ),
                categories = categories,
            ),
            DikcizUndoContext.system(
                "testPlaceForBackup",
                skipJournalReason = "test",
            ),
        )

        // Legacy v1/v2 payloads carrying this real config
        // (with its "type": "categories" widget) parse.
        val configText = configFile(environment).readText()
        assertTrue(configText.contains("\"categories\""))
        for (version in listOf(1, 2)) {
            val legacy = JSONObject()
                .put("version", version)
                .put("createdAt", 5L)
                .put("configuration", JSONObject(configText))
                .put(
                    "files",
                    JSONArray().put(
                        DikcizBackupV3.fileRow(
                            "config.json",
                            configText.toByteArray(Charsets.UTF_8),
                        ),
                    ),
                )
                .put("chat", JSONObject())
                .put("includesApiKeys", false)
            val parsed = DikcizBackupV3.parsePayload(legacy)
            assertEquals(version, parsed.version)
            assertTrue(
                parsed.configuration.toString()
                    .contains("\"categories\""),
            )
        }

        // Real backup, then diverge and restore.
        val backup = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_CREATE,
            JSONObject().put(
                "passphrase", "example-passphrase-123",
            ),
        )
        val diverged = store.loadOrCreate().let { current ->
            current.copy(
                pages = current.pages.filterNot {
                    it.id == "categories-page"
                },
                categories = DikcizCategoriesConfiguration(),
            )
        }
        store.save(
            diverged,
            DikcizUndoContext.system(
                "testDivergeFromBackup",
                skipJournalReason = "test",
            ),
        )
        val preview = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_PREVIEW,
            JSONObject()
                .put("path", backup.getString("path"))
                .put("passphrase", "example-passphrase-123"),
        )
        val restored = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_RESTORE,
            JSONObject()
                .put("previewId", preview.getString("previewId"))
                .put("sha256", preview.getString("sha256"))
                .put("confirm", true),
        )
        assertEquals("restored", restored.getString("state"))
        assertEquals(0, preview.getInt("migratedCategoriesWidgets"))
        assertEquals(0, restored.getInt("migratedCategoriesWidgets"))

        val loaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(
            loaded.pages.flatMap { it.widgets }
                .none { it is CategoriesHomeWidget },
        )
        assertEquals(categories, loaded.categories)
    }

    @Test
    fun editDialogNoticeExistsAndMcpNoLongerOffersWidget() {
        val context = RuntimeEnvironment.getApplication()
        val notice = context.getString(
            R.string.dikciz_categories_widget_grandfathered_notice,
        )
        assertTrue(notice.contains("app drawer"))
        assertTrue(notice.contains("removing it keeps"))

        val dialogs = source("DikcizSettingsDialogs.kt")
        assertTrue(
            dialogs.contains(
                "dikciz_categories_widget_grandfathered_notice",
            ),
        )
        val mcp = source("DikcizMcpControlPlane.kt")
        assertFalse(mcp.contains("grandfathered"))
        assertFalse(mcp.contains("topCountArgument"))
        assertTrue(mcp.contains("categories widget was removed"))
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
            openAsset = { name ->
                File(assets, name).inputStream()
            },
        )
    }

    private fun configFile(
        environment: HomeStorageEnvironment,
    ): File = environment.sharedStorageRoot
        .walkTopDown()
        .first { it.isFile && it.name == "config.json" }

    private fun categoriesSubtree(
        environment: HomeStorageEnvironment,
    ): String {
        val root = JSONObject(configFile(environment).readText())
        return root.getJSONObject("launcher")
            .getJSONObject("categories")
            .toString()
    }

    private fun source(name: String): String {
        val roots = listOf(
            File("src/dikciz/kotlin/org/fossify/home/dikciz"),
            File(
                "app/src/dikciz/kotlin/org/fossify/home/dikciz",
            ),
        )
        return roots.map { File(it, name) }
            .first { it.isFile }
            .readText()
    }
}
