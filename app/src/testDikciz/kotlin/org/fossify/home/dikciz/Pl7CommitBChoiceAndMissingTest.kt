package org.fossify.home.dikciz

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import java.util.concurrent.TimeUnit
import org.fossify.home.R
import org.fossify.home.dikciz.home.showShortcutOverflowSheet
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiNumberStepper
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * PL-7 Commit B behavioral tests:
 *  - 7.3 Theme choice sheet (4 swatches, tap live-previews, Back returns old,
 *    "Use" keeps, unreadable theme file shows exact reason)
 *  - 7.3 Gestures all-targets (all 8 targets settable, no "set up in automation")
 *  - 7.3 Numbers (UiNumberStepper label + unit + limits + +/- clamping)
 *  - 7.4a/7.4b Missing rows (dockHeightDp, shortcut-row, lock-layout,
 *    search-providers, categories, app-names, profiles, limits)
 *  - N7 Shortcut overflow sheet uses UiRow (Switch for toggles, Nothing for actions)
 *  - dockCount "<n> fit on this screen" note
 *  - Chrome Change/Add kit sheet (no AlertDialog)
 *  - Unified Device+Automation access list (one rendered row, both IDs lead there)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Pl7CommitBChoiceAndMissingTest {

    private var savedHomeConfigStore: HomeConfigStore? = null

    @After
    fun restoreHomeConfigStore() {
        val original = savedHomeConfigStore ?: return
        savedHomeConfigStore = null
        DikcizControlPlaneRuntime::class.java
            .getDeclaredField("homeConfigStore")
            .apply { isAccessible = true }
            .set(DikcizControlPlaneRuntime, original)
    }

    private fun buildActivity(
        configure: (HomeConfiguration) -> HomeConfiguration = { it },
    ): DikcizHomeActivity {
        var captured: DikcizHomeActivity? = null
        val root = UiHomeScenes.build(
            RuntimeEnvironment.getApplication(),
            UiHomeScene(
                configure = configure,
                after = { captured = it },
            ),
        )
        val activity = checkNotNull(captured)
        val field = DikcizControlPlaneRuntime::class.java
            .getDeclaredField("homeConfigStore")
            .apply { isAccessible = true }
        if (savedHomeConfigStore == null) {
            savedHomeConfigStore = field.get(DikcizControlPlaneRuntime) as? HomeConfigStore
        }
        val tempRoot = File(activity.filesDir, "pl7-b-storage-${System.nanoTime()}").apply {
            mkdirs()
        }
        val testStore = HomeConfigStore(
            activity,
            HomeStorageEnvironment(
                sharedStorageRoot = tempRoot,
                appPrivateFilesDir = activity.filesDir,
                hasSharedStorageAccess = { true },
                openAsset = { name -> activity.assets.open(name) },
                isOverrideRoot = true,
            ),
        )
        field.set(DikcizControlPlaneRuntime, testStore)
        activity.homeConfiguration?.let { cfg ->
            testStore.save(
                cfg,
                DikcizUndoContext(
                    actorLabel = "owner:test",
                    actorKind = "ownerUi",
                    commandType = "test.seed",
                    summary = "Seed test config",
                    owner = true,
                ),
            )
        }
        (root.parent as? ViewGroup)?.removeView(root)
        activity.setContentView(root)
        return activity
    }

    private fun collectTexts(view: View): List<String> {
        val out = mutableListOf<String>()
        if (view is TextView && view.visibility == View.VISIBLE) {
            val t = view.text?.toString().orEmpty()
            if (t.isNotEmpty()) out += t
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                out += collectTexts(view.getChildAt(i))
            }
        }
        return out
    }

    private fun <T : View> collectViews(view: View, clazz: Class<T>): List<T> {
        val out = mutableListOf<T>()
        if (clazz.isInstance(view)) out += clazz.cast(view)!!
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                out += collectViews(view.getChildAt(i), clazz)
            }
        }
        return out
    }

    private fun idleOverlay() {
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
    }

    private fun findClickableWithText(root: View, expectedText: String): View {
        val textView = collectViews(root, TextView::class.java)
            .last { it.visibility == View.VISIBLE && it.text?.toString() == expectedText }
        var current: View? = textView
        while (current != null) {
            if (current.isClickable) return current
            current = current.parent as? View
        }
        error("No clickable ancestor for '$expectedText'")
    }

    @Test
    fun themeSheetPreviewsImmediatelyBackRestoresAndUsePersists() {
        val activity = buildActivity()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.APPEARANCE)

        val initialThemeId = activity.homeConfiguration?.selectedThemeID
        val initialPalette = UiTheme.current

        activity.showThemePicker(SettingsBack.Clear)
        val overlay = checkNotNull(activity.overlayHostOrNull())
        assertTrue("Theme picker should open in kit UiOverlayHost", overlay.hasModal)
        assertNull("Theme picker should not open AlertDialog", activity.activeDialog)

        // Pick a different theme tile inside the sheet via registered theme semantic IDs.
        val themeTiles = activity.automationViews.entries
            .filter { it.key.startsWith("theme:") }
        assertTrue("Theme sheet should render >= 2 theme tiles", themeTiles.size >= 2)
        val initialKey = initialThemeId?.let { "theme:$it" }
        val otherEntry = themeTiles.first { it.key != initialKey }
        otherEntry.value.performClick()
        assertNotEquals(
            "Tapping a theme tile must live-preview immediately",
            initialPalette,
            UiTheme.current,
        )
        assertEquals(
            "Live preview must not persist before tapping Use",
            initialThemeId,
            activity.homeConfiguration?.selectedThemeID,
        )

        // Back / dismiss must restore original palette.
        assertTrue(overlay.handleBack())
        idleOverlay()
        assertFalse(overlay.hasModal)
        assertEquals(
            "Back must restore the previous palette",
            initialPalette,
            UiTheme.current,
        )
        assertEquals(
            "Back must leave selectedThemeID unchanged",
            initialThemeId,
            activity.homeConfiguration?.selectedThemeID,
        )

        // Open again, select another theme, and tap Use to persist.
        activity.showThemePicker(SettingsBack.Clear)
        val candidate = activity.automationViews.entries
            .first { it.key.startsWith("theme:") && it.key != initialKey }
        candidate.value.performClick()
        val useButton = collectViews(overlay, TextView::class.java)
            .first { it.text?.toString() == activity.getString(R.string.dikciz_settings_theme_use) }
        useButton.performClick()
        idleOverlay()
        assertFalse("Use closes the theme sheet", overlay.hasModal)
        assertEquals(
            "Use must persist the selected theme",
            candidate.key.removePrefix("theme:"),
            activity.homeConfiguration?.selectedThemeID,
        )
    }

    @Test
    fun unreadableThemeFileShowsExactReasonInCatalogAndSheet() {
        val activity = buildActivity()
        val themesDir = File(activity.filesDir, "test-themes-broken")
        themesDir.mkdirs()
        val broken = File(themesDir, "broken-demo.json")
        broken.writeText("{ not valid json")
        try {
            val catalog = DikcizThemeStore(activity, themesDir).loadCatalog()
            val rejected = catalog.rejectedThemes.firstOrNull { it.fileName == "broken-demo.json" }
            assertNotNull("Broken theme file must be recorded in rejectedThemes", rejected)
            assertTrue(
                "Rejected reason must be non-blank",
                rejected!!.reason.isNotBlank(),
            )

            val content = buildThemeSheetContent(
                context = activity,
                themes = catalog.themes,
                rejectedThemes = catalog.rejectedThemes,
                selectedId = null,
                paletteForTheme = { it.uiPalette(dark = true) },
                onPreview = {},
                onUse = {},
                onCancel = {},
            )
            val texts = collectTexts(content).joinToString("\n")
            assertTrue(
                "Theme sheet must show broken filename and exact reason: $texts",
                texts.contains("broken-demo.json") && texts.contains(rejected.reason),
            )
        } finally {
            broken.delete()
            themesDir.deleteRecursively()
        }
    }

    @Test
    fun gestureSheetOffersAllTargetsWithNoDeadAutomationEntries() {
        val activity = buildActivity { cfg ->
            cfg.copy(
                profiles = DikcizProfilesConfiguration(
                    activeProfileId = "work",
                    profiles = listOf(
                        DikcizLayoutProfile(
                            id = "work",
                            title = "Work",
                            pageIds = cfg.pages.map { it.id },
                            homePageId = cfg.homePageID,
                            selectedPageId = cfg.selectedPageID,
                        ),
                    ),
                ),
            )
        }
        val host = activity.settingsHost()
        host.open(SettingsScreenId.GESTURES_DOCK)

        val row = SettingsRegistry.byId("settings:item:gesture-double-tap")!!
        host.performRow(row)
        val overlay = checkNotNull(activity.overlayHostOrNull())
        assertTrue(overlay.hasModal)
        val sheetText = collectTexts(overlay).joinToString("\n")
        assertFalse(
            "Dead 'set up in automation' text must be gone: $sheetText",
            sheetText.contains("set up in automation", ignoreCase = true),
        )
        // Verify selectable target kinds appear (removed context modes is excluded, PL-10 W1).
        listOf(
            R.string.dikciz_settings_gesture_none,
            R.string.dikciz_settings_gesture_open_drawer,
            R.string.dikciz_settings_gesture_open_search,
            R.string.dikciz_settings_gesture_action_page,
            R.string.dikciz_settings_gesture_action_profile,
            R.string.dikciz_settings_gesture_action_app,
            R.string.dikciz_settings_gesture_action_dnd,
        ).forEach { labelRes ->
            val label = activity.getString(labelRes)
            assertTrue("Missing gesture action '$label' in sheet", sheetText.contains(label))
        }
        assertFalse(
            "Removed Activate a mode must not appear in gesture picker (W1)",
            sheetText.contains(activity.getString(R.string.dikciz_settings_gesture_action_mode)),
        )

        // Tap Toggle Do Not Disturb and verify persisted.
        val dndLabel = activity.getString(R.string.dikciz_settings_gesture_action_dnd)
        findClickableWithText(overlay, dndLabel).performClick()
        idleOverlay()
        assertEquals(
            DikcizGestureActionKind.ToggleDnd,
            activity.homeConfiguration?.gestures
                ?.mapping(DikcizGesture.DoubleTapEmpty)?.action?.kind,
        )

        // Also test SelectPage sub-picker.
        host.performRow(row)
        val pageLabel = activity.getString(R.string.dikciz_settings_gesture_action_page)
        findClickableWithText(overlay, pageLabel).performClick()
        val firstPageTitle = activity.homeConfiguration!!.pages.first().title
        findClickableWithText(overlay, firstPageTitle).performClick()
        idleOverlay()
        val savedMapping = activity.homeConfiguration!!.gestures
            .mapping(DikcizGesture.DoubleTapEmpty)
        assertEquals(DikcizGestureActionKind.SelectPage, savedMapping.action.kind)
        assertEquals(activity.homeConfiguration!!.pages.first().id, savedMapping.action.pageId)
    }

    @Test
    fun numberStepperClampsAtMinAndMaxAndShowsLabelUnitLimits() {
        val context = RuntimeEnvironment.getApplication()
        var lastValue = -1
        val stepper = UiNumberStepper(context).configure(
            label = "Taskbar height",
            unit = "dp",
            value = 48,
            min = 48,
            max = 96,
            step = 4,
            onValueChanged = { lastValue = it },
        )
        val texts = collectTexts(stepper).joinToString(" ")
        assertTrue("Shows label: $texts", texts.contains("Taskbar height"))
        assertTrue("Shows unit: $texts", texts.contains("dp"))
        assertTrue("Shows limits: $texts", texts.contains("48") && texts.contains("96"))
        assertFalse("Minus button disabled at min", stepper.minusButton.isEnabled)
        assertTrue("Plus button enabled at min", stepper.plusButton.isEnabled)

        stepper.plusButton.performClick()
        assertEquals(52, stepper.value)
        assertEquals(52, lastValue)
        assertTrue(stepper.minusButton.isEnabled)

        stepper.setValue(96)
        assertFalse("Plus button disabled at max", stepper.plusButton.isEnabled)
        stepper.plusButton.performClick()
        assertEquals("Value clamped at max", 96, stepper.value)
    }

    @Test
    fun dockCountFitNoteShownOnlyWhenChosenExceedsScreenFit() {
        val context = RuntimeEnvironment.getApplication()
        assertNull(context.dockCountFitNote(chosenCount = 5, fitCount = 7))
        assertNull(context.dockCountFitNote(chosenCount = 7, fitCount = 7))
        assertEquals(
            "7 fit on this screen",
            context.dockCountFitNote(chosenCount = 8, fitCount = 7),
        )

        val activity = buildActivity { cfg ->
            cfg.copy(chrome = cfg.chrome.copy(dockCount = 8, dockHeightDp = 72))
        }
        val fit = activity.taskbarFitCount()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.GESTURES_DOCK)
        activity.showDockCountSheet()
        val overlay = checkNotNull(activity.overlayHostOrNull())
        assertTrue(overlay.hasModal)
        if (8 > fit) {
            val texts = collectTexts(overlay).joinToString("\n")
            assertTrue(
                "Expected '$fit fit on this screen' note in sheet: $texts",
                texts.contains("$fit fit on this screen"),
            )
        }
    }

    @Test
    fun n7ShortcutOverflowSheetUsesUiRowsWithSwitchesForTogglesAndNothingForActions() {
        val activity = buildActivity()
        val overlay = checkNotNull(activity.overlayHostOrNull())

        var toggled = false
        var actionFired = false
        activity.showShortcutOverflowSheet(
            listOf(
                DikcizLauncherControlView.Entry(
                    label = "Shizuku",
                    icon = null,
                    semanticID = "shortcut:overflow:shizuku",
                    toggleOn = true,
                    onSelected = { toggled = true },
                ),
                DikcizLauncherControlView.Entry(
                    label = "App list",
                    icon = null,
                    semanticID = "shortcut:overflow:drawer",
                    toggleOn = null,
                    onSelected = { actionFired = true },
                ),
            ),
        )
        assertTrue(overlay.hasModal)
        val buttons = collectViews(overlay, UiButton::class.java)
        assertEquals("N7: no UiButton stack in overflow sheet", 0, buttons.size)
        val texts = collectTexts(overlay).joinToString("\n")
        assertFalse("N7: no '· On' text hack", texts.contains("· On"))
        assertFalse("N7: no '· Off' text hack", texts.contains("· Off"))

        val rows = collectViews(overlay, UiRow::class.java)
        assertEquals(2, rows.size)
        assertTrue("Toggle row uses Switch trailing checked=true", rows[0].switchChecked)
        rows[0].performClick()
        idleOverlay()
        assertTrue(toggled)
        assertFalse("Sheet dismissed after tap", overlay.hasModal)

        // Reopen and tap action row.
        activity.showShortcutOverflowSheet(
            listOf(
                DikcizLauncherControlView.Entry(
                    label = "App list",
                    icon = null,
                    semanticID = "shortcut:overflow:drawer",
                    toggleOn = null,
                    onSelected = { actionFired = true },
                ),
            ),
        )
        collectViews(overlay, UiRow::class.java).first().performClick()
        assertTrue(actionFired)
    }

    @Test
    fun chromeDockEditOpensKitSheetWithRowsNotAlertDialog() {
        val activity = buildActivity()
        activity.showDockEditSheet(0)
        val overlay = checkNotNull(activity.overlayHostOrNull())
        assertTrue("Chrome Change/Add opens kit sheet", overlay.hasModal)
        assertNull("Chrome Change/Add does not open AlertDialog", activity.activeDialog)
        val rows = collectViews(overlay, UiRow::class.java)
        assertTrue("Chrome kit sheet uses UiRow items", rows.isNotEmpty())
    }

    @Test
    fun unifiedAccessListHasOneEntranceAndBothIdsOpenSameList() {
        val powerRendered = SettingsRegistry.of(SettingsScreenId.POWER_AUTOMATION)
            .filter { it.rendered }
            .map { it.id }
        assertTrue("settings:automation is rendered", "settings:automation" in powerRendered)
        assertFalse(
            "settings:item:device-access is not a second rendered entrance",
            "settings:item:device-access" in powerRendered,
        )
        assertFalse(
            "settings:automation:full-access is inside the Access list, not a duplicate row",
            "settings:automation:full-access" in powerRendered,
        )

        val activity = buildActivity()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.POWER_AUTOMATION)

        // Activate settings:automation -> opens Access dialog with full-access setup inside.
        assertEquals(RowResult.Activated, host.activate("settings:automation"))
        assertNotNull(activity.activeDialog)
        assertTrue(activity.activeDialog!!.isShowing)
        assertNotNull(
            "Unified Access list contains full device access control",
            activity.automationViews[DikcizHomeActivity.SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS],
        )
        activity.activeDialog?.dismiss()

        // Activate settings:item:device-access -> opens the EXACT same Access dialog.
        assertEquals(RowResult.Activated, host.activate("settings:item:device-access"))
        assertNotNull(activity.activeDialog)
        assertTrue(activity.activeDialog!!.isShowing)
        assertNotNull(
            "settings:item:device-access leads to the same Access list",
            activity.automationViews[DikcizHomeActivity.SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS],
        )
    }

    @Test
    fun missing74aAnd74bRowsOpenKitSheets() {
        val activity = buildActivity()
        val host = activity.settingsHost()
        val overlay = checkNotNull(activity.overlayHostOrNull())

        val rowsToTest = listOf(
            SettingsScreenId.GESTURES_DOCK to "settings:item:dock-height",
            SettingsScreenId.GESTURES_DOCK to "settings:item:shortcut-row",
            SettingsScreenId.HOME_GRID to "settings:item:lock-layout",
            SettingsScreenId.SEARCH_PREDICTIONS to "settings:item:search-providers",
            SettingsScreenId.APPS to "settings:item:categories",
            SettingsScreenId.APPS to "settings:item:app-names",
            SettingsScreenId.POWER_AUTOMATION to "settings:item:profiles",
            SettingsScreenId.POWER_AUTOMATION to "settings:item:limits",
        )
        rowsToTest.forEach { (screen, rowId) ->
            host.open(screen)
            val row = SettingsRegistry.byId(rowId)
            assertNotNull("Missing row $rowId", row)
            host.performRow(row!!)
            assertTrue("Row $rowId should open a kit sheet", overlay.hasModal)
            assertTrue("Back dismisses sheet for $rowId", overlay.handleBack())
            assertFalse("Sheet dismissed for $rowId", overlay.hasModal)
        }
    }
}
