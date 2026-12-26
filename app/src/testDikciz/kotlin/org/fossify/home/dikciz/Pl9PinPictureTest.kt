package org.fossify.home.dikciz

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.util.ReflectionHelpers

/**
 * PL-9.2/9.3 pictures: Android's pin question as a sheet (light, dark, large type, locked layout) and the gesture
 * picker with Android's screens in it. Invented apps only (P-11).
 */
@RunWith(RobolectricTestRunner::class)
class Pl9PinPictureTest : UiStageTest() {

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizPinRequests.resetForTest()
        UiHomeScenes.registerInventedApps()
    }

    @After
    fun restore() {
        DikcizPinRequests.resetForTest()
        DikcizPinUndo.resetForTest()
        UiHomeScenes.reset()
        applyFontScale(1.0f)
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))

    private class Request(
        override val shortcut: ShortcutInfo? = null,
        override val widget: AppWidgetProviderInfo? = null,
    ) : DikcizPinRequest {
        override fun isValid(): Boolean = true

        override fun accept(options: Bundle?): Boolean = false
    }

    private fun installIcon(index: Int) = Shadows.shadowOf(context.packageManager)
        .setApplicationIcon("example.invented.app$index", UiFixtures.icon(index))

    private fun shortcut(): Request {
        installIcon(2)
        val info = ShortcutInfo.Builder(context, "inbox")
            .setShortLabel("Unread mail")
            .setActivity(ComponentName("example.invented.app2", "example.invented.app2.Main"))
            .setIntent(Intent(Intent.ACTION_VIEW))
            .build()
        ReflectionHelpers.setField(info, "mPackageName", "example.invented.app2")
        return Request(shortcut = info)
    }

    private fun widget(): Request {
        installIcon(10)
        val receiver = ActivityInfo().apply {
            packageName = "example.invented.app10"
            name = "example.invented.app10.Widget"
            nonLocalizedLabel = "Kite forecast"
            applicationInfo = ApplicationInfo().apply { packageName = "example.invented.app10" }
        }
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName(receiver.packageName, receiver.name)
            minWidth = 180
            minHeight = 100
        }
        ReflectionHelpers.setField(info, "providerInfo", receiver)
        return Request(widget = info)
    }

    /** Three pages: Home, Travel and a locked Work page; or every page locked. */
    private fun pages(allLocked: Boolean) {
        val store = HomeConfigStore(context.applicationContext)
        val configuration = store.loadOrCreate()
        val home = configuration.pages.first { it.id == configuration.homePageID }
        store.save(
            configuration.copy(
                pages = listOf(
                    home.copy(title = "Home", locked = allLocked),
                    HomePage("travel", "Travel", PagePosition(1, 0), emptyList(), locked = allLocked),
                    HomePage("work", "Work", PagePosition(2, 0), emptyList(), locked = true),
                ),
                selectedPageID = home.id,
            ),
            DikcizUndoContext.fromActor(DikcizActor.ownerUi("test"), "test", summary = "pages"),
        )
    }

    @Test
    fun shortcutLight() = question("158-pin-shortcut-light", shortcut(), dark = false)

    @Test
    fun widgetDark() = question("159-pin-widget-dark", widget(), dark = true)

    @Test
    fun shortcutFont13() = question("160-pin-shortcut-font-1-3", shortcut(), dark = false, fontScale = 1.3f)

    @Test
    fun widgetFont20() = question("161-pin-widget-font-2-0", widget(), dark = true, fontScale = 2.0f)

    @Test
    fun lockedLayoutLight() = question("162-pin-layout-locked-light", shortcut(), dark = false, locked = true)

    private fun question(
        name: String,
        request: DikcizPinRequest,
        dark: Boolean,
        fontScale: Float = 1.0f,
        locked: Boolean = false,
    ) {
        pages(allLocked = locked)
        applyFontScale(fontScale)
        UiKitScenes.installPalette(dark = dark)
        DikcizPinRequests.reader = { _, _ -> request }
        val activity = Robolectric.buildActivity(
            DikcizPinRequestActivity::class.java,
            Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT),
        ).create().start().resume().visible().get()
        idle()
        assertNotNull(activity.findViewById<View>(R.id.dikciz_pin_cancel))
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val root = content.getChildAt(0)
        content.removeView(root)
        // The asking app stays behind the sheet; a plain colour stands for it.
        val frame = FrameLayout(context).apply {
            setBackgroundColor(if (dark) BEHIND_DARK else BEHIND_LIGHT)
            addView(root)
        }
        capture(name, frame, fontScale = fontScale)
        audit(frame)
    }

    @Test
    fun gesturePickerDark() = picker("163-gesture-actions-dark", UiMode.Dark, fontScale = 1.0f)

    @Test
    fun gesturePickerFont20() = picker("164-gesture-actions-font-2-0", UiMode.Light, fontScale = 2.0f)

    private fun picker(name: String, mode: UiMode, fontScale: Float) {
        applyFontScale(fontScale)
        val root = UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                after = { activity ->
                    activity.settingsHost().open(SettingsScreenId.GESTURES_DOCK)
                    idle()
                    checkNotNull(activity.automationViews["settings:item:gesture-double-tap"]).performClick()
                    idle()
                    // Scroll the list to the new actions.
                    val last = checkNotNull(
                        activity.automationViews[gestureChoiceID(DikcizGestureActionKind.HomeMenu)],
                    )
                    last.requestRectangleOnScreen(android.graphics.Rect(0, 0, last.width, last.height), true)
                    idle()
                },
            ),
        )
        capture(name, root, fontScale = fontScale)
    }

    private fun audit(view: View) = assertEquals(
        "",
        UiAudit.audit(view)
            .map { it.key() }
            // Scrolling content extends past the viewport bottom.
            .filterNot { it.startsWith("r7|") && "ScrollView" in it }
            .joinToString("\n"),
    )

    private companion object {
        const val BEHIND_LIGHT = 0xFFB8C4D4.toInt()
        const val BEHIND_DARK = 0xFF26303C.toInt()
    }
}
