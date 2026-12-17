package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T3 re-review residual blockers (0.43.2): whole-dialog hidden
 * protection for app-actions/destructive dialogs, mutation-echo
 * redaction, snapshot count nulling on re-filter, and the
 * unusedSinceDays cap. Pure-logic only; activity/accessibility
 * wiring is covered by the helpers these tests pin.
 */
class DikcizT3ReReviewTest {
    private fun access(vararg permissions: String) = DikcizRemoteAccess(
        "0123456789abcdef", "test", permissions.toSet(),
    ) { true }

    private fun tokenActor(vararg permissions: String) =
        DikcizActor.token(access(*permissions))

    // ---- B2a. Whole hidden-referencing dialog ----------------------

    @Test
    fun hiddenDialogBoundsOnlyForHiddenDialogWithoutAuthority() {
        val dialog = intArrayOf(100, 200, 900, 1400)
        // Hidden-referencing dialog + no authority: mask/gate whole.
        assertTrue(
            dikcizHiddenDialogBounds(
                dialog, dialogReferencesHidden = true, allowHidden = false,
            )!!.contentEquals(dialog),
        )
        // Hidden authority: no masking/gating.
        assertNull(
            dikcizHiddenDialogBounds(
                dialog, dialogReferencesHidden = true, allowHidden = true,
            ),
        )
        // Ordinary dialog: untouched.
        assertNull(
            dikcizHiddenDialogBounds(
                dialog, dialogReferencesHidden = false, allowHidden = false,
            ),
        )
        // No dialog published.
        assertNull(
            dikcizHiddenDialogBounds(
                null, dialogReferencesHidden = true, allowHidden = false,
            ),
        )
    }

    @Test
    fun gestureInsideHiddenDialogDenied() {
        fun tapAt(x: Int, y: Int) = DikcizAccessibilityGesture.fromFields(
            snapshotID = "s",
            kind = DikcizAccessibilityGestureKind.Tap,
            durationMilliseconds = 50L,
            humanize = false,
            targetWidth = null,
            targetHeight = null,
        ) { field -> mapOf("x" to x, "y" to y).getValue(field) }
        // The dialog's generic Confirm button: inside the dialog
        // rectangle, outside every per-view hidden bound.
        val dialog = intArrayOf(100, 200, 900, 1400)
        val gateBounds = listOfNotNull(
            dikcizHiddenDialogBounds(
                dialog, dialogReferencesHidden = true, allowHidden = false,
            ),
        )
        assertTrue(
            dikcizHiddenGestureDenied(
                tapAt(500, 1300), allowHidden = false,
                foregroundIsFrecency = true, hiddenBounds = gateBounds,
                pixelsPerMillimetre = 10f,
            ),
        )
        // Outside the dialog (and off the launcher) stays allowed.
        assertFalse(
            dikcizHiddenGestureDenied(
                tapAt(500, 1800), allowHidden = false,
                foregroundIsFrecency = true, hiddenBounds = gateBounds,
                pixelsPerMillimetre = 10f,
            ),
        )
        assertFalse(
            dikcizHiddenGestureDenied(
                tapAt(500, 1300), allowHidden = false,
                foregroundIsFrecency = false, hiddenBounds = gateBounds,
                pixelsPerMillimetre = 10f,
            ),
        )
        // With hidden authority the gate list is empty.
        assertTrue(
            listOfNotNull(
                dikcizHiddenDialogBounds(
                    dialog, dialogReferencesHidden = true, allowHidden = true,
                ),
            ).isEmpty(),
        )
    }

    @Test
    fun boundsIntersectForDialogNodeGate() {
        val dialog = intArrayOf(100, 200, 900, 1400)
        // Confirm button inside the dialog.
        assertTrue(
            dikcizBoundsIntersect(intArrayOf(600, 1250, 850, 1350), dialog),
        )
        // Node below the dialog.
        assertFalse(
            dikcizBoundsIntersect(intArrayOf(600, 1500, 850, 1600), dialog),
        )
        // Touching edges do not intersect; empty/malformed neither.
        assertFalse(
            dikcizBoundsIntersect(intArrayOf(900, 200, 1000, 1400), dialog),
        )
        assertFalse(
            dikcizBoundsIntersect(intArrayOf(100, 200, 100, 1400), dialog),
        )
        assertFalse(dikcizBoundsIntersect(intArrayOf(1, 2, 3), dialog))
    }

    // ---- B2b. Mutation echoes --------------------------------------

    @Test
    fun mutationEchoesRedactHiddenTitleAndProvider() {
        val hidden = setOf("com.hidden")
        val appWidget = AppHomeWidget(
            id = "w1", title = "Notes",
            component = "com.hidden/.Main",
            displayStyle = AppWidgetDisplayStyle.IconWithLabel,
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 1, 1),
        )
        // widgetManage delete echo: custom title redacted without
        // hidden authority, intact with it.
        assertNull(
            DikcizWebWidgetContext.mutationTitleEcho(
                appWidget, hidden, maySeeHidden = false,
            ),
        )
        assertEquals(
            "Notes",
            DikcizWebWidgetContext.mutationTitleEcho(
                appWidget, hidden, maySeeHidden = true,
            ),
        )
        val provider = ProviderHomeWidget(
            id = "w2", title = "Bank widget",
            provider = "com.hidden/.Widget",
            appWidgetID = 7, enabled = true,
            cell = DikcizGridRectangle(1, 0, 1, 1),
        )
        assertNull(
            DikcizWebWidgetContext.mutationTitleEcho(
                provider, hidden, maySeeHidden = false,
            ),
        )
        // providerManage add/reconfigure component echo.
        assertNull(
            DikcizWebWidgetContext.providerComponentEcho(
                provider.provider, hidden, maySeeHidden = false,
            ),
        )
        assertEquals(
            "com.hidden/.Widget",
            DikcizWebWidgetContext.providerComponentEcho(
                provider.provider, hidden, maySeeHidden = true,
            ),
        )
        // Visible widgets/providers echo normally.
        val visible = appWidget.copy(component = "com.a/.Main")
        assertEquals(
            "Notes",
            DikcizWebWidgetContext.mutationTitleEcho(
                visible, hidden, maySeeHidden = false,
            ),
        )
        assertEquals(
            "com.a/.Widget",
            DikcizWebWidgetContext.providerComponentEcho(
                "com.a/.Widget", hidden, maySeeHidden = false,
            ),
        )
        // Group title is the owner's group name, not a hidden
        // app's identity; widgetGet keeps it, delete echo too.
        val group = AppGroupHomeWidget(
            id = "w3", title = "Group",
            components = listOf("com.a/.Main", "com.hidden/.Main"),
            enabled = true,
            cell = DikcizGridRectangle(2, 0, 1, 1),
        )
        assertEquals(
            "Group",
            DikcizWebWidgetContext.mutationTitleEcho(
                group, hidden, maySeeHidden = false,
            ),
        )
    }

    // ---- B2c. Snapshot counts --------------------------------------

    @Test
    fun snapshotCountsNullWhenHiddenNotInTruncatedDetail() {
        // Notification section rechecks the second gate on
        // read (T7 review B2); this test is about count nulling
        // under an open gate.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                notification = DikcizPrivileged.GateState(
                    enabled = true, epoch = 0,
                ),
            ),
        )
        // Count fixture: the hidden package is absent from the
        // truncated detail (not in the newest-20 recentlyInstalled,
        // notifications beyond the byPackage top-50), yet both
        // aggregate counts include it — launchableCount counts its
        // three components, notifications count its three
        // notifications. Subtracting listed removals (zero) would
        // leak both; re-filter must null the counts.
        val sections = JSONObject()
            .put(
                "apps", JSONObject()
                    .put("available", true)
                    .put("launchableCount", 10)
                    .put(
                        "recentlyInstalled", JSONArray()
                            .put(
                                JSONObject().put("package", "com.a")
                                    .put("firstInstallTime", 2),
                            )
                            .put(
                                JSONObject().put("package", "com.b")
                                    .put("firstInstallTime", 1),
                            ),
                    ),
            )
            .put(
                "notifications", JSONObject()
                    .put("available", true)
                    .put("count", 5)
                    .put(
                        "byPackage", JSONObject()
                            .put("com.a", 1).put("com.b", 1),
                    ),
            )
        val actor = tokenActor("apps.read", "notifications.read")
        val filtered = DikcizStateSnapshot.filterSections(
            sections, actor, setOf("com.hidden"),
        )
        val apps = filtered.getJSONObject("apps")
        assertEquals(2, apps.getJSONArray("recentlyInstalled").length())
        assertTrue(apps.isNull("launchableCount"))
        val notifications = filtered.getJSONObject("notifications")
        assertTrue(notifications.isNull("count"))
        assertEquals(
            1, notifications.getJSONObject("byPackage").getInt("com.a"),
        )

        // Fresh capture under the same hide list: counts already
        // exclude hidden packages and stay numeric.
        val captured = DikcizStateSnapshot.filterSections(
            sections, actor, setOf("com.hidden"),
            countsMayIncludeHidden = false,
        )
        assertEquals(
            10, captured.getJSONObject("apps").getInt("launchableCount"),
        )
        assertEquals(
            5, captured.getJSONObject("notifications").getInt("count"),
        )

        // No hide list applies (hidden authority / nothing
        // hidden): stored counts stay numeric on re-filter.
        val unhidden = DikcizStateSnapshot.filterSections(
            sections, actor, emptySet(),
        )
        assertEquals(
            10, unhidden.getJSONObject("apps").getInt("launchableCount"),
        )
        assertEquals(
            5, unhidden.getJSONObject("notifications").getInt("count"),
        )
    }

    // ---- B4. unusedSinceDays cap -----------------------------------

    @Test
    fun unusedSinceDaysCappedAtLookbackBound() {
        assertEquals(365, DikcizUsageAnalytics.MAXIMUM_UNUSED_SINCE_DAYS)
        // The accepted maximum is exactly the lookback the scan
        // honours: no silent truncation above it.
        assertEquals(
            365,
            DikcizUsageAnalytics.lookbackDays(
                90, DikcizUsageAnalytics.MAXIMUM_UNUSED_SINCE_DAYS,
            ),
        )
        val now = 1000L * DikcizFrecencyScoring.DAY_MILLISECONDS
        val used400DaysAgo =
            now - 400L * DikcizFrecencyScoring.DAY_MILLISECONDS
        // At the cap the answer is exact, not truncated-lookback
        // "never used" for a larger request validation now rejects.
        assertTrue(
            DikcizUsageAnalytics.isUnused(used400DaysAgo, 365, now),
        )
        assertFalse(
            DikcizUsageAnalytics.isUnused(
                now - 364L * DikcizFrecencyScoring.DAY_MILLISECONDS,
                365, now,
            ),
        )
    }
}
