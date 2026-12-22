package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlWidgetAppMenuBridgeTest {
    private fun payload(
        packageName: String = "com.example.app",
        componentName: String? = "com.example.app/.Main",
        userSerial: Any? = null,
        rect: JSONObject = JSONObject()
            .put("left", 10).put("top", 20)
            .put("right", 110).put("bottom", 120),
    ): JSONObject {
        val document = JSONObject()
            .put("packageName", packageName)
            .put("rect", rect)
        componentName?.let { document.put("componentName", it) }
        userSerial?.let { document.put("userSerial", it) }
        return document
    }

    @Test
    fun gestureGateRejectsStaleAndAcceptsRecentTouch() {
        assertFalse(HtmlWidgetAppMenuBridge.gestureGateOpen(5000, 0))
        assertFalse(HtmlWidgetAppMenuBridge.gestureGateOpen(5000, 3999))
        assertTrue(HtmlWidgetAppMenuBridge.gestureGateOpen(5000, 4000))
        assertTrue(HtmlWidgetAppMenuBridge.gestureGateOpen(5000, 4999))
        assertFalse(HtmlWidgetAppMenuBridge.gestureGateOpen(5000, 5001))
    }

    @Test
    fun rectClampsInsideWebViewBounds() {
        val bounds = HtmlWidgetAppMenuBridge.clampToWebView(
            rect = HtmlWidgetAppMenuBridge.CssRect(-500.0, -500.0, 5000.0, 5000.0),
            scale = 2f,
            webLeftPx = 100,
            webTopPx = 200,
            webWidthPx = 800,
            webHeightPx = 600,
        )
        assertEquals(AppAnchorBounds(100f, 200f, 900f, 800f), bounds)
        val inside = HtmlWidgetAppMenuBridge.clampToWebView(
            rect = HtmlWidgetAppMenuBridge.CssRect(10.0, 20.0, 110.0, 120.0),
            scale = 2f,
            webLeftPx = 100,
            webTopPx = 200,
            webWidthPx = 800,
            webHeightPx = 600,
        )
        assertEquals(AppAnchorBounds(120f, 240f, 320f, 440f), inside)
    }

    @Test
    fun malformedPayloadsAreRejected() {
        assertNull(HtmlWidgetAppMenuBridge.parse(null))
        assertNull(HtmlWidgetAppMenuBridge.parse(JSONObject()))
        assertNull(
            HtmlWidgetAppMenuBridge.parse(
                payload(componentName = "com.other.app/.Main"),
            ),
        )
        assertNull(
            HtmlWidgetAppMenuBridge.parse(payload(userSerial = -1)),
        )
        assertNull(
            HtmlWidgetAppMenuBridge.parse(payload(userSerial = "10")),
        )
        assertNull(
            HtmlWidgetAppMenuBridge.parse(
                payload(
                    rect = JSONObject().put("left", 50).put("top", 0)
                        .put("right", 10).put("bottom", 10),
                ),
            ),
        )
        val ok = HtmlWidgetAppMenuBridge.parse(payload(userSerial = 10))!!
        assertEquals(10L, ok.userSerial)
        assertEquals(
            "com.example.app/.Main#u10",
            ok.targetKey()?.serializedKey(),
        )
    }

    @Test
    fun unknownOrHiddenPackageDoesNotMatchCatalogue() {
        val parsed = HtmlWidgetAppMenuBridge.parse(payload())!!
        assertTrue(
            HtmlWidgetAppMenuBridge.matchesCatalogue(
                parsed, setOf("com.example.app/.Main"), emptySet(),
            ),
        )
        assertFalse(
            HtmlWidgetAppMenuBridge.matchesCatalogue(
                parsed, setOf("com.other.app/.Main"), emptySet(),
            ),
        )
        assertFalse(
            HtmlWidgetAppMenuBridge.matchesCatalogue(
                parsed,
                setOf("com.example.app/.Main"),
                setOf("com.example.app"),
            ),
        )
    }

    @Test
    fun workSerialNeedsSerializedCatalogueKey() {
        // Bare component in the catalogue proves only the
        // personal copy; a work serial must match #u<serial>.
        val work = HtmlWidgetAppMenuBridge.parse(
            payload(userSerial = 10),
        )!!
        assertFalse(
            HtmlWidgetAppMenuBridge.matchesCatalogue(
                work, setOf("com.example.app/.Main"), emptySet(),
            ),
        )
        assertTrue(
            HtmlWidgetAppMenuBridge.matchesCatalogue(
                work,
                setOf("com.example.app/.Main#u10"),
                emptySet(),
            ),
        )
    }

    @Test
    fun frecencyAndDikcizAliasesShareOpenAppMenu() {
        // page-api.js assigns one frozen object to both names;
        // pin the contract in source so the alias cannot drift.
        val api = java.io.File(
            "src/dikciz/assets/web/page-api.js",
        ).takeIf { it.exists() }?.readText()
            ?: java.io.File(
                "app/src/dikciz/assets/web/page-api.js",
            ).readText()
        assertTrue(api.contains("window.frecency = window.dikciz"))
        assertTrue(api.contains("openAppMenu"))
        assertTrue(api.contains("\"openAppMenu\""))
    }

    @Test
    fun bridgeClaimBeforeNativeLongPressSuppressesWidgetEdit() {
        // P2.2-F3 (1): claim taken synchronously on bridge
        // thread, before any UI post runs, suppresses native.
        val claim = HtmlAppMenuGestureClaim()
        val gesture = claim.onTouchDown()
        val claimed = claim.claimCurrentGesture()
        assertEquals(gesture, claimed)
        assertTrue(claim.isClaimed(gesture))
        assertTrue(claim.suppressNativeLongPress(gesture))
        assertFalse(claim.nativeFiredFor(gesture))
    }

    @Test
    fun delayedValidClaimAfterNativeFireSupersedesWidgetEdit() {
        // P2.2-F3 (2): native fired first (extreme lag), valid
        // bridge call for same gesture must dismiss widget-edit
        // before app popup (single-overlay; host order pinned
        // in AppSurfacePopupWiringTest).
        val claim = HtmlAppMenuGestureClaim()
        val gesture = claim.onTouchDown()
        assertFalse(claim.suppressNativeLongPress(gesture))
        claim.recordNativeLongPress(gesture)
        val claimed = claim.claimCurrentGesture()
        assertEquals(gesture, claimed)
        assertTrue(claim.nativeFiredFor(claimed))
    }

    @Test
    fun invalidClaimReleasesAndDoesNotSupersede() {
        // P2.2-F3 (3): validation failure clears the claim;
        // host returns false before any dismissal (wiring pin).
        val claim = HtmlAppMenuGestureClaim()
        val gesture = claim.onTouchDown()
        claim.recordNativeLongPress(gesture)
        claim.claimCurrentGesture()
        claim.clearClaimIf(gesture)
        assertFalse(claim.isClaimed(gesture))
        assertFalse(claim.suppressNativeLongPress(gesture))
        // Clearing a stale seq never clears a newer claim.
        val next = claim.onTouchDown()
        claim.claimCurrentGesture()
        claim.clearClaimIf(gesture)
        assertTrue(claim.isClaimed(next))
    }

    @Test
    fun nextTouchDownResetsClaimForEmptyBackgroundHold() {
        // P2.2-F3 (4): subsequent ACTION_DOWN increments seq;
        // empty-background hold (no openAppMenu) opens
        // widget-edit cleanly.
        val claim = HtmlAppMenuGestureClaim()
        val first = claim.onTouchDown()
        claim.claimCurrentGesture()
        val second = claim.onTouchDown()
        assertTrue(second > first)
        assertFalse(claim.isClaimed(second))
        assertFalse(claim.suppressNativeLongPress(second))
        assertFalse(claim.nativeFiredFor(second))
    }
}
