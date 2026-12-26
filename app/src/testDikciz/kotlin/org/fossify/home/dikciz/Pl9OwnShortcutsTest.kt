package org.fossify.home.dikciz

import android.content.Context
import android.content.Intent
import android.os.Looper
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.xmlpull.v1.XmlPullParser

/** PL-9.6 Frecency's own app shortcuts: Search and Settings, naming this very package. */
@RunWith(RobolectricTestRunner::class)
class Pl9OwnShortcutsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @After
    fun restore() {
        UiHomeScenes.reset()
    }

    private data class Declared(val id: String, val targetPackage: String, val targetClass: String, val kind: String)

    private fun declared(): List<Declared> {
        val parser = context.resources.getXml(R.xml.dikciz_shortcuts)
        val android = "http://schemas.android.com/apk/res/android"
        val found = mutableListOf<Declared>()
        var id = ""
        var targetPackage = ""
        var targetClass = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            fun value(name: String) = parser.getAttributeValue(android, name).orEmpty()
            when (parser.name) {
                "shortcut" -> id = value("shortcutId")
                "intent" -> {
                    targetPackage = value("targetPackage")
                    targetClass = value("targetClass")
                }
                "extra" -> found += Declared(id, targetPackage, targetClass, value("value"))
            }
        }
        return found
    }

    /** Android does not resolve a string resource here, so the build writes the ID in. */
    @Test
    fun searchAndSettingsNameThisPackageLiterally() {
        val activity = DikcizShortcutActivity::class.java.name
        assertEquals(
            listOf(
                Declared(DikcizOwnShortcuts.SEARCH, context.packageName, activity, "search"),
                Declared(DikcizOwnShortcuts.SETTINGS, context.packageName, activity, "settings"),
            ),
            declared(),
        )
    }

    private fun started(kind: String): Intent {
        val intent = Intent(context, DikcizShortcutActivity::class.java)
            .putExtra("eu.psyb0t.dikciz.launcher.SHORTCUT_KIND", kind)
        val activity = Robolectric.buildActivity(DikcizShortcutActivity::class.java, intent).create().get()
        return checkNotNull(Shadows.shadowOf(activity).nextStartedActivity) { "$kind started nothing" }
    }

    @Test
    fun eachShortcutGoesHomeForWhatItNames() {
        val search = started("search")
        assertEquals(DikcizHomeActivity::class.java.name, search.component?.className)
        assertEquals("search", search.getStringExtra(DikcizShortcutActivity.EXTRA_HOME_SURFACE))
        val settings = started("settings")
        assertEquals(DikcizHomeActivity::class.java.name, settings.component?.className)
        assertEquals(Intent.ACTION_APPLICATION_PREFERENCES, settings.action)
    }

    @Test
    fun searchOpensTheAppListWithItsFieldFocused() {
        var ran = false
        UiHomeScenes.build(
            context,
            UiHomeScene(
                after = { activity ->
                    activity.openSearch("ownShortcut")
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
                    assertTrue(activity.appDrawer.isOpen)
                    assertTrue(activity.appDrawer.searchInput.isFocused)
                    ran = true
                },
            ),
        )
        assertTrue(ran)
    }
}
