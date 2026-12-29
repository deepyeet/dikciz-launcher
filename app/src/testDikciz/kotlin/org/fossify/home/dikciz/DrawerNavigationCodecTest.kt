package org.fossify.home.dikciz

import org.fossify.home.dikciz.drawer.DikcizDrawerCodec
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigation
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec
import org.fossify.home.dikciz.drawer.DrawerBackMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * D30-1: `launcher.drawerNavigation` strict sibling codec,
 * frozen `launcher.drawer` shape, hard-privilege rollback
 * classification, and share-backup travel / old-schema
 * import (a share without the namespace reads as default).
 */
class DrawerNavigationCodecTest {

    private fun launcher(json: String): JSONObject = JSONObject(json)

    private fun parse(json: String): DikcizDrawerNavigation =
        DikcizDrawerNavigationCodec.parseOptional(
            launcher(json), "launcher",
        )

    @Test
    fun absentAndNullMeanOnePressDefault() {
        for (json in listOf(
            "{}",
            """{"drawerNavigation":null}""",
            """{"drawerNavigation":{"version":1}}""",
        )) {
            val parsed = parse(json)
            assertTrue(json, parsed.isDefault)
            assertEquals(
                DrawerBackMode.OnePress, parsed.effectiveBackBehavior,
            )
        }
    }

    @Test
    fun explicitValuesRoundTripIncludingOnePress() {
        for (mode in DrawerBackMode.entries) {
            val value = DikcizDrawerNavigation(backBehavior = mode)
            assertFalse(value.isDefault)
            val json = with(DikcizDrawerNavigationCodec) {
                value.toJson()
            }
            assertEquals(1, json.getInt("version"))
            assertEquals(mode.persistedValue, json.getString("backBehavior"))
            val reparsed = parse(
                JSONObject().put("drawerNavigation", json).toString(),
            )
            assertEquals(value, reparsed)
        }
    }

    @Test
    fun strictCodecRejectsUnknownBadVersionAndBadValue() {
        for (json in listOf(
            """{"drawerNavigation":{"version":1,"sideways":true}}""",
            """{"drawerNavigation":{"version":2,"backBehavior":"layered"}}""",
            """{"drawerNavigation":{"version":1,"backBehavior":"sideways"}}""",
            """{"drawerNavigation":{"version":1,"backBehavior":3}}""",
            """{"drawerNavigation":"layered"}""",
        )) {
            try {
                parse(json)
                fail("accepted $json")
            // detekt: refusal is the assertion
            } catch (expected: HomeConfigException) {
                // Quarantined cleanly on load, refused strict.
            }
        }
    }

    @Test
    fun frozenDrawerNamespaceStillRejectsBackBehavior() {
        assertEquals(
            setOf(
                "layout", "openKeyboard",
                "showSuggestions", "searchHidden",
            ),
            DikcizDrawerCodec.KEYS,
        )
        try {
            DikcizDrawerCodec.parseOptional(
                launcher(
                    """{"drawer":{"backBehavior":"layered"}}""",
                ),
                "launcher",
            )
            fail("launcher.drawer accepted backBehavior")
        // detekt: refusal is the assertion
        } catch (expected: HomeConfigException) {
            // Downgrade safety: frozen shape unchanged.
        }
    }

    @Test
    fun rollbackTouchingDrawerNavigationIsHardPrivilege() {
        val base = JSONObject(
            """{"version":4,"launcher":{"home":{}}}""",
        )
        val changed = JSONObject(
            """{"version":4,"launcher":{"home":{},
               "drawerNavigation":{"version":1,
               "backBehavior":"layered"}}}""",
        )
        assertTrue(
            DikcizConfigDiff.touchesHardPrivilege(base, changed),
        )
        assertTrue(
            DikcizConfigDiff.touchesHardPrivilege(changed, base),
        )
        assertFalse(
            DikcizConfigDiff.touchesHardPrivilege(base, JSONObject(base.toString())),
        )
    }

    @Test
    fun shareBackupCarriesNavigationAndOldSchemaImports() {
        fun config(nav: String?): JSONObject {
            val launcher = JSONObject()
                .put("home", JSONObject().put("pages", org.json.JSONArray()))
            if (nav != null) {
                launcher.put("drawerNavigation", JSONObject(nav))
            }
            return JSONObject()
                .put("version", 4)
                .put("launcher", launcher)
        }
        // New share: enum preference travels.
        val share = DikcizBackupV3.shareConfiguration(
            config("""{"version":1,"backBehavior":"layered"}"""),
        )
        val sharedNav = share.getJSONObject("launcher")
            .getJSONObject("drawerNavigation")
        assertEquals("layered", sharedNav.getString("backBehavior"))
        assertEquals(
            DrawerBackMode.Layered,
            DikcizDrawerNavigationCodec.parseOptional(
                share.getJSONObject("launcher"), "launcher",
            ).effectiveBackBehavior,
        )
        // Old-schema share (no namespace): imports as default,
        // and sharing it does not invent the namespace.
        val oldShare = DikcizBackupV3.shareConfiguration(config(null))
        assertFalse(
            oldShare.getJSONObject("launcher")
                .has("drawerNavigation"),
        )
        assertEquals(
            DrawerBackMode.OnePress,
            DikcizDrawerNavigationCodec.parseOptional(
                oldShare.getJSONObject("launcher"), "launcher",
            ).effectiveBackBehavior,
        )
    }
}
