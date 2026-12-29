package org.fossify.home.dikciz

import android.app.AlertDialog
import android.os.Looper
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

/**
 * PL-7 Commit C: the real power pages and the style editor,
 * opened on a real Activity. State rows, readable policy, the
 * one delete rule, Stop all, field limits and pictures.
 */
@RunWith(RobolectricTestRunner::class)
class Pl7PowerPagesTest : UiStageTest() {

    private val opened = mutableListOf<DikcizHomeActivity>()
    private val running =
        mutableListOf<org.robolectric.android.controller.ActivityController<DikcizHomeActivity>>()

    @After
    fun restoreGlobals() {
        // A dialog left showing would hide later tests' messages.
        opened.forEach { it.activeDialog?.dismiss() }
        opened.clear()
        idle()
        // Live activities would pile up in the test heap.
        running.forEach { it.pause().stop().destroy() }
        running.clear()
        idle()
        UiHomeScenes.reset()
        DikcizRootUx.probeInFlight.set(false)
        DikcizRootGate.resetForTest()
        applyFontScale(1.0f)
    }

    private fun open(
        mode: UiMode = UiMode.Light,
        show: DikcizHomeActivity.() -> Unit,
    ): DikcizHomeActivity {
        var shown: DikcizHomeActivity? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                after = { activity ->
                    shown = activity
                    opened.add(activity)
                    // The control runtime outlives a test: start
                    // every page from "no password set".
                    java.io.File(activity.remoteAccessAuth.status().file).delete()
                    activity.show()
                },
            ),
        )
        idle()
        return checkNotNull(shown)
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    /** A visible activity that is destroyed after the test. */
    private fun running(): DikcizHomeActivity {
        val controller = org.robolectric.Robolectric
            .buildActivity(DikcizHomeActivity::class.java)
            .create().visible()
        running.add(controller)
        idle()
        return controller.get().also(opened::add)
    }

    /**
     * [open] without the Home scene: behaviour tests need no
     * picture, and the scene's activities are never released.
     */
    private fun launch(show: DikcizHomeActivity.() -> Unit): DikcizHomeActivity {
        val activity = running()
        activity.homeConfiguration = activity.homeConfigStore.loadFreshStarterConfiguration()
        activity.renderConfiguration()
        idle()
        java.io.File(activity.remoteAccessAuth.status().file).delete()
        activity.show()
        idle()
        return activity
    }

    private fun views(root: View): List<View> = buildList {
        fun walk(view: View) {
            if (view.visibility != View.VISIBLE) return
            add(view)
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) walk(view.getChildAt(index))
            }
        }
        walk(root)
    }

    private fun DikcizHomeActivity.page(): UiPage = activeDialog as UiPage

    private fun DikcizHomeActivity.pageRoot(): View =
        page().window!!.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)

    private fun DikcizHomeActivity.pageViews(): List<View> = views(pageRoot())

    private fun DikcizHomeActivity.pageTexts(): List<String> =
        pageViews().filterIsInstance<TextView>().map { it.text.toString() }

    @Test
    fun bridgeRowsSayOnOffOrWhatIsMissing() {
        val activity = launch { showBridgesSettings() }
        val states = listOf(
            R.string.dikciz_state_on,
            R.string.dikciz_state_off,
            R.string.dikciz_state_on_missing_app,
            R.string.dikciz_state_cannot_run,
            R.string.dikciz_state_permission_missing,
            R.string.dikciz_state_broken,
        ).map(activity::getString)
        val rows = activity.pageViews().filterIsInstance<UiRow>()
            .map { it.contentDescription.toString() }
            .filter { description -> states.any { description.endsWith(", $it") } }
        assertEquals(rows.toString(), BRIDGE_COUNT, rows.size)
        // A fresh install has every bridge off.
        val off = activity.getString(R.string.dikciz_state_off)
        assertTrue(rows.toString(), rows.all { it.endsWith(", $off") })
    }

    @Test
    fun gateStateNamesThePermissionThatIsMissing() {
        assertEquals(DikcizBridgeUx.State.Off, privilegedGateState(false, false, false))
        assertEquals(DikcizBridgeUx.State.PermissionMissing, privilegedGateState(false, true, false))
        assertEquals(DikcizBridgeUx.State.On, privilegedGateState(false, true, true))
        assertEquals(DikcizBridgeUx.State.Broken, privilegedGateState(true, true, true))
    }

    @Test
    fun policyPageReadsWithoutRawJson() {
        val activity = launch { showPolicySettings() }
        val texts = activity.pageTexts()
        assertTrue(texts.contains(activity.getString(R.string.dikciz_policy_rules_heading)))
        val raw = texts.filter { '{' in it || '}' in it || "\":" in it }
        assertEquals(emptyList<String>(), raw)
    }

    @Test
    fun removalsAreRedAndComeLast() {
        val pages: List<DikcizHomeActivity.() -> Unit> = listOf(
            { showLifecycleSettings() },
            { showRemoteAccessAuthSettings() },
        )
        pages.forEach { show ->
            val activity = launch(show = show)
            val title = activity.page().titleView.text
            val all = activity.pageViews()
            val danger = activity.getString(R.string.dikciz_remove_heading)
            val heading = all.filterIsInstance<TextView>().single { it.text.toString() == danger }
            assertEquals("$title", UiTheme.current.error, heading.currentTextColor)
            val body = heading.parent as ViewGroup
            val later = (body.indexOfChild(heading) + 1 until body.childCount)
                .map(body::getChildAt)
            assertTrue("$title has no removal", later.isNotEmpty())
            val headings = later.filterIsInstance<TextView>()
                .filter { it.currentTextColor == UiTheme.current.accent && !it.isClickable }
            assertEquals("$title", emptyList<TextView>(), headings)
        }
    }

    private fun DikcizHomeActivity.firstRemovalVerb(): View {
        val heading = pageViews().filterIsInstance<TextView>()
            .single { it.text.toString() == getString(R.string.dikciz_remove_heading) }
        val body = heading.parent as ViewGroup
        return body.getChildAt(body.indexOfChild(heading) + 1)
    }

    @Test
    fun removalAsksBeforeItActs() {
        val activity = launch {
            remoteAccessAuth.setPasswordFromPhone("invented-passphrase-1234".toCharArray())
            showRemoteAccessAuthSettings()
        }
        assertTrue(activity.firstRemovalVerb().performClick())
        idle()
        val dialog = activity.activeDialog
        assertTrue("$dialog", dialog is AlertDialog)
        val confirm = activity.automationViews.keys.single { it.endsWith(":confirm") }
        assertNotNull(activity.automationViews[confirm])
        val message = (dialog as AlertDialog).findViewById<TextView>(android.R.id.message)
        assertTrue(message!!.text.isNotBlank())
        // Asking changed nothing.
        assertTrue(activity.remoteAccessAuth.status().configured)
    }

    /** An armed verb still ignores a click that is not a finger. */
    @Test
    fun armedRemovalRefusesASyntheticClick() {
        val activity = launch { showLifecycleSettings() }
        val page = activity.page()
        activity.firstRemovalVerb().performClick()
        idle()
        assertTrue(activity.activeDialog === page)
    }

    @Test
    fun passwordFieldsStayMasked() {
        val activity = launch { showRemoteAccessAuthSettings() }
        val passwords = activity.pageViews().filterIsInstance<EditText>().filter {
            it.inputType and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        assertTrue(passwords.isNotEmpty())
        passwords.forEach {
            assertTrue(it.transformationMethod is PasswordTransformationMethod)
        }
    }

    private fun DikcizHomeActivity.stopAll(): View =
        automationViews.getValue("settings:automation:stop-all")

    private fun remoteAccessOn(): DikcizHomeActivity.() -> Unit = {
        remoteAccessAuth.setPasswordFromPhone("invented-passphrase-1234".toCharArray())
        remoteAccessAuth.setEnabledFromPhone(true)
        showAutomationSettings()
    }

    /** 7.6: the question says what stops and what stays. */
    @Test
    fun stopAllAsksFirstAndCancelChangesNothing() {
        val activity = launch(show = remoteAccessOn())
        assertTrue(activity.stopAll().performClick())
        idle()
        assertTrue(activity.remoteAccessAuth.status().enabled)
        val dialog = activity.activeDialog as AlertDialog
        val message = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
        assertEquals(activity.getString(R.string.dikciz_stop_all_question), message)
        assertTrue(message, "Widgets" in message && "bridges" in message)
        val verb = activity.automationViews
            .getValue("settings:automation:stop-all:confirm") as TextView
        assertEquals("Stop", verb.text.toString())

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertTrue(activity.remoteAccessAuth.status().enabled)
        assertTrue(activity.activeDialog is UiPage)
        assertFalse("settings:automation:stop-all:confirm" in activity.automationViews)
    }

    @Test
    fun stopAllConfirmedPausesRemoteAccessAndReturnsToAccess() {
        val activity = launch(show = remoteAccessOn())
        activity.stopAll().performClick()
        idle()
        activity.automationViews.getValue("settings:automation:stop-all:confirm").performClick()
        idle()
        assertFalse(activity.remoteAccessAuth.status().enabled)
        assertTrue(activity.remoteAccessAuth.status().configured)
        assertTrue(
            activity.pageTexts().contains(activity.getString(R.string.dikciz_stop_all_stopped)),
        )
    }

    @Test
    fun stopAllWithNothingToStopAsksNothing() {
        val activity = launch { showAutomationSettings() }
        val page = activity.page()
        activity.stopAll().performClick()
        idle()
        assertTrue(activity.activeDialog is UiPage)
        assertFalse("settings:automation:stop-all:confirm" in activity.automationViews)
        assertFalse(activity.remoteAccessAuth.status().enabled)
        assertNotNull(page)
    }

    /** One name: the row says Access, so do the page and its window. */
    @Test
    fun accessPageIsNamedAccess() {
        val activity = launch { showAutomationSettings() }
        val page = activity.page()
        assertEquals("Access", page.titleView.text.toString())
        // What TalkBack announces when the window appears.
        assertEquals("Access", page.window!!.attributes.title.toString())
        assertTrue("settings:automation:close" in activity.automationViews)
    }

    private fun DikcizHomeActivity.editStyle(initial: DikcizStyle, saved: (DikcizStyle) -> Unit) {
        showAppearanceDialog(
            target = DikcizHomeActivity.AppearanceEditorTarget(
                semanticID = "widget:sample",
                scope = "widget",
                widgetID = "sample",
            ),
            title = "Appearance: Sample",
            initialStyle = initial,
            onReset = { true },
            onSave = { style ->
                saved(style)
                true
            },
        )
    }

    private fun DikcizHomeActivity.styleInput(control: String): EditText =
        automationViews.getValue("appearance:widget:sample:$control") as EditText

    private fun DikcizHomeActivity.styleAction(action: String): View =
        automationViews.getValue("appearance:widget:sample:$action")

    @Test
    fun styleFieldsNameTheirLimitsAndUnits() {
        val activity = launch { editStyle(DikcizStyle()) {} }
        fun label(control: String) = activity.styleInput(control).contentDescription.toString()
        assertTrue(label("border-radius"), "0–512 dp" in label("border-radius"))
        assertTrue(label("padding-all"), "0–512 dp" in label("padding-all"))
        assertTrue(label("margin-all"), "0–512 dp" in label("margin-all"))
        assertTrue(label("text-size"), "1–256 sp" in label("text-size"))
        assertTrue(label("background-opacity"), "0–1" in label("background-opacity"))
        assertTrue(label("background-color"), "#RRGGBB" in label("background-color"))
    }

    @Test
    fun styleOutOfRangeIsRefusedAtTheField() {
        var saved: DikcizStyle? = null
        val activity = launch { editStyle(DikcizStyle()) { saved = it } }
        val page = activity.page()
        activity.styleInput("border-radius").setText("999")
        activity.styleAction("save").performClick()
        idle()
        assertNull(saved)
        assertTrue(page.isShowing)
        val error = activity.pageTexts().single { "must be 0 to 512" in it }
        assertTrue(error, "Corner radius" in error)

        activity.styleInput("border-radius").setText("12")
        activity.styleAction("save").performClick()
        idle()
        assertEquals(12, saved?.border?.radiusDP)
        assertFalse(page.isShowing)
    }

    @Test
    fun styleSampleFollowsTheFields() {
        val activity = launch { editStyle(DikcizStyle()) {} }
        val sample = activity.pageViews().filterIsInstance<TextView>().single {
            it.text.toString() == activity.getString(R.string.dikciz_appearance_sample_text)
        }
        activity.styleInput("text-size").setText("30")
        idle()
        val scaled = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            30f,
            activity.resources.displayMetrics,
        )
        assertEquals(scaled, sample.textSize, 0.5f)
        activity.styleInput("text-color").setText("#B91C1C")
        idle()
        assertEquals(0xFFB91C1C.toInt(), sample.currentTextColor)
        // A half-typed value keeps the last good sample.
        activity.styleInput("text-color").setText("#B9")
        idle()
        assertEquals(0xFFB91C1C.toInt(), sample.currentTextColor)
    }

    @Test
    fun styleChoicesOpenInPlace() {
        val activity = launch { editStyle(DikcizStyle()) {} }
        val page = activity.page()
        activity.styleAction("background-color-picker").performClick()
        val swatch = activity.pageViews().single {
            it.contentDescription?.toString() ==
                activity.getString(R.string.dikciz_appearance_use_color_description, "#3A78B4")
        }
        swatch.performClick()
        assertEquals("#3A78B4", activity.styleInput("background-color").text.toString())
        activity.styleAction("font-picker").performClick()
        val inherited = activity.getString(R.string.dikciz_appearance_inherited)
        assertTrue(
            activity.pageViews().any {
                it.contentDescription?.toString() ==
                    activity.getString(R.string.dikciz_appearance_use_font_description, inherited)
            },
        )
        // No window stacked on the page.
        assertTrue(activity.activeDialog === page)
    }

    /** A running Home that can save its configuration. */
    private fun savingHome(
        widgets: (HomePage) -> List<HomeWidget> = { it.widgets },
    ): DikcizHomeActivity {
        // Saving needs the shared configuration tree.
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("shared")
        val appOps = context.getSystemService(android.app.AppOpsManager::class.java)
        Shadows.shadowOf(appOps).setMode(
            "android:manage_external_storage",
            android.os.Process.myUid(),
            context.packageName,
            android.app.AppOpsManager.MODE_ALLOWED,
        )
        val activity = running()
        // Fresh: the tree outlives a test.
        activity.homeConfigStore.loadOrCreate()
        val starter = activity.homeConfigStore.loadFreshStarterConfiguration()
        val selected = starter.selectedPage()!!
        val seeded = starter.replacePage(selected.id) { it.copy(widgets = widgets(it)) }
        activity.homeConfigStore.save(
            seeded,
            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
        )
        activity.homeConfiguration = activity.homeConfigStore.loadOrCreate()
        activity.renderConfiguration()
        idle()
        return activity
    }

    private fun DikcizHomeActivity.widgetsNow(): List<HomeWidget> =
        homeConfiguration!!.selectedPage()!!.widgets

    private fun DikcizHomeActivity.windowTexts(): List<TextView> =
        views(window.decorView).filterIsInstance<TextView>()

    private fun DikcizHomeActivity.undoButtons(): List<TextView> =
        windowTexts().filter { it.text.toString() == "Undo" }

    /** One tap removes a widget, so the message offers Undo (P-8). */
    @Test
    fun removingAWidgetOffersUndo() {
        val activity = savingHome()
        val before = activity.widgetsNow()
        val victim = before.first()

        activity.deleteTopLevelWidget(victim.id)
        idle()
        assertFalse(activity.widgetsNow().any { it.id == victim.id })

        assertTrue(activity.undoButtons().single().performClick())
        idle()
        assertEquals(before, activity.widgetsNow())
    }

    /** P-7: an Undo that cannot restore says why. */
    @Test
    fun undoIntoATakenCellSaysWhyNothingCameBack() {
        val activity = savingHome()
        val victim = activity.widgetsNow().first()
        activity.deleteTopLevelWidget(victim.id)
        idle()
        val squatter = AppHomeWidget(
            id = "squatter",
            title = "Squatter",
            component = "example.invented.app/example.invented.app.Main",
            enabled = true,
            cell = victim.cell,
        )
        assertTrue(
            activity.updateSelectedPage { page -> page.copy(widgets = page.widgets + squatter) },
        )
        idle()

        activity.undoButtons().single().performClick()
        idle()

        assertFalse(activity.widgetsNow().any { it.id == victim.id })
        assertTrue(activity.widgetsNow().any { it.id == "squatter" })
        val expected = activity.getString(R.string.dikciz_widget_undo_cell_taken, victim.title)
        val shown = activity.windowTexts().map { it.text.toString() }
        assertTrue(shown.toString(), expected in shown)
    }

    /**
     * Android deletes a provider widget's binding on removal,
     * so Undo could only bring back a dead box: ask instead.
     */
    @Test
    fun removingAProviderWidgetAsksAndOffersNoUndo() {
        val clock = ProviderHomeWidget(
            id = "clock",
            title = "Clock",
            provider = "example.invented.clock/example.invented.clock.Widget",
            appWidgetID = 42,
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 4, 2),
        )
        val activity = savingHome { listOf(clock) }

        activity.deleteTopLevelWidget(clock.id)
        idle()
        assertEquals(listOf("clock"), activity.widgetsNow().map { it.id })
        val question = activity.activeDialog as AlertDialog
        question.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals(listOf("clock"), activity.widgetsNow().map { it.id })

        activity.deleteTopLevelWidget(clock.id)
        idle()
        (activity.activeDialog as AlertDialog)
            .getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(emptyList<String>(), activity.widgetsNow().map { it.id })
        assertTrue(activity.undoButtons().isEmpty())
    }

    private fun picture(
        name: String,
        mode: UiMode = UiMode.Light,
        fontScale: Float = 1.0f,
        show: DikcizHomeActivity.() -> Unit,
    ) {
        applyFontScale(fontScale)
        val activity = open(mode, show)
        val root = activity.pageRoot()
        (root.parent as ViewGroup).removeView(root)
        val frame = FrameLayout(context).apply {
            setBackgroundColor(UiTheme.current.background)
            val density = resources.displayMetrics.density
            val width = (WIDTH_DP * density).toInt()
            val height = (HEIGHT_DP * density).toInt()
            minimumWidth = width
            minimumHeight = height
            addView(root, FrameLayout.LayoutParams(width, height))
        }
        capture(name, frame, fontScale = fontScale)
        // Audit the whole page: lay it out tall enough that no
        // row sits half under the footer.
        val tall = (AUDIT_HEIGHT_DP * frame.resources.displayMetrics.density).toInt()
        frame.minimumHeight = tall
        root.layoutParams = FrameLayout.LayoutParams(frame.width, tall)
        frame.measure(
            View.MeasureSpec.makeMeasureSpec(frame.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(tall, View.MeasureSpec.EXACTLY),
        )
        frame.layout(0, 0, frame.width, tall)
        assertEquals(
            "",
            UiAudit.audit(frame)
                .map { it.key() }
                // Scrolling page content extends past viewport bottom.
                .filterNot { it.startsWith("r7|") && "ScrollView" in it }
                .joinToString("\n"),
        )
    }

    @Test
    fun pictureBridgesLight() = picture("101-power-bridges-light") { showBridgesSettings() }

    @Test
    fun pictureBridgesDark() = picture("102-power-bridges-dark", UiMode.Dark) { showBridgesSettings() }

    @Test
    fun picturePolicyDark() = picture("103-power-policy-dark", UiMode.Dark) { showPolicySettings() }

    @Test
    fun pictureAccessLight() = picture("104-power-access-light") { showAutomationSettings() }

    @Test
    fun pictureAccessFont20() = picture("105-power-access-font-2-0", fontScale = 2.0f) {
        showAutomationSettings()
    }

    @Test
    fun pictureLifecycleLight() = picture("106-power-lifecycle-light") { showLifecycleSettings() }

    @Test
    fun pictureStyleEditorLight() = picture("107-style-editor-light") {
        editStyle(DikcizStyle()) {}
    }

    @Test
    fun pictureStyleEditorDark() = picture("108-style-editor-dark", UiMode.Dark) {
        editStyle(DikcizStyle()) {}
    }

    @Test
    fun pictureStyleEditorFont13() = picture("109-style-editor-font-1-3", fontScale = 1.3f) {
        editStyle(DikcizStyle()) {}
    }

    @Test
    fun pictureStyleEditorFont20() = picture("110-style-editor-font-2-0", fontScale = 2.0f) {
        editStyle(DikcizStyle()) {}
    }

    @Test
    fun pictureRootAccessNeverOnLight() = picture("252-power-root-never-on-light") {
        DikcizRootGate.resetForTest(DikcizRootGate.State(DikcizRootGate.Phase.NeverOn))
        showRootAccessSettings()
    }

    @Test
    fun pictureRootAccessOnDark() = picture("253-power-root-on-dark", UiMode.Dark) {
        DikcizRootGate.resetForTest(DikcizRootGate.State(DikcizRootGate.Phase.On, epoch = 1_700_000_000_000L))
        showRootAccessSettings()
    }

    @Test
    fun pictureRootAccessOffUncheckedFont13() = picture("254-power-root-off-unchecked-font-1-3", fontScale = 1.3f) {
        DikcizRootGate.resetForTest(DikcizRootGate.State(DikcizRootGate.Phase.OffUnchecked))
        showRootAccessSettings(feedback = getString(R.string.dikciz_root_after_off))
    }

    @Test
    fun pictureRootAccessDamagedFont20() = picture("255-power-root-damaged-font-2-0", fontScale = 2.0f) {
        DikcizRootGate.resetForTest(DikcizRootGate.State(DikcizRootGate.Phase.Damaged))
        showRootAccessSettings()
    }

    @Test
    fun pictureTermuxLight() = picture("256-power-termux-light") {
        showTermuxSettings()
    }

    @Test
    fun pictureTermuxDark() = picture("257-power-termux-dark", UiMode.Dark) {
        showTermuxSettings()
    }

    private companion object {
        const val BRIDGE_COUNT = 4
        const val WIDTH_DP = 412
        const val HEIGHT_DP = 915
        const val AUDIT_HEIGHT_DP = 6000
    }
}
