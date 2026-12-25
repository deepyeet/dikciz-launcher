package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * On-widget data-consent prompt: bridge-reply mapping, plain
 * message wording, prompt queue/dismiss state and the consent
 * patch shape. The native overlay/dialog and the real-touch
 * arming need a device; the consent write itself reuses the
 * phone-only dataSurfaceUpdate handler covered by the T8
 * tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DikcizDataConsentPromptTest {

    private val resources
        get() = RuntimeEnvironment.getApplication().resources

    private fun projectionRequest(kind: String): JSONObject =
        JSONObject()
            .put("type", DikcizDataSurface.TYPE_PROJECTION)
            .put("kind", kind)

    private fun errorResponse(code: String): JSONObject =
        JSONObject()
            .put("type", DikcizAutomationControlPlane.TYPE_ERROR)
            .put("code", code)

    private fun resultResponse(): JSONObject =
        JSONObject()
            .put("type", DikcizAutomationControlPlane.TYPE_RESULT)
            .put("result", JSONObject())

    // ---- bridge reply mapping ------------------------------------

    @Test
    fun noConsentFailureMapsToItsKind() {
        for (kind in DikcizDataSurface.PROJECTION_KINDS) {
            assertEquals(
                kind,
                DikcizDataConsentPrompt.noConsentKind(
                    projectionRequest(kind),
                    errorResponse(
                        DikcizDataSurface.ERROR_NO_CONSENT,
                    ),
                ),
            )
        }
    }

    @Test
    fun otherRepliesNeverPrompt() {
        // A different error is not a consent ask.
        assertNull(
            DikcizDataConsentPrompt.noConsentKind(
                projectionRequest("clock"),
                errorResponse("busy"),
            ),
        )
        // A successful read is not a consent ask.
        assertNull(
            DikcizDataConsentPrompt.noConsentKind(
                projectionRequest("clock"),
                resultResponse(),
            ),
        )
        // Only dataProjection refusals prompt; a widget cannot
        // fabricate a prompt from another command's error.
        assertNull(
            DikcizDataConsentPrompt.noConsentKind(
                JSONObject().put("type", "homeGet")
                    .put("kind", "clock"),
                errorResponse(DikcizDataSurface.ERROR_NO_CONSENT),
            ),
        )
        // Unknown kinds are not served, so never prompted for.
        assertNull(
            DikcizDataConsentPrompt.noConsentKind(
                projectionRequest("everything"),
                errorResponse(DikcizDataSurface.ERROR_NO_CONSENT),
            ),
        )
    }

    @Test
    fun successMapsToItsKindOnlyForProjections() {
        assertEquals(
            "agenda",
            DikcizDataConsentPrompt.successKind(
                projectionRequest("agenda"),
                resultResponse(),
            ),
        )
        assertNull(
            DikcizDataConsentPrompt.successKind(
                projectionRequest("agenda"),
                errorResponse(DikcizDataSurface.ERROR_NO_CONSENT),
            ),
        )
        assertNull(
            DikcizDataConsentPrompt.successKind(
                JSONObject().put("type", "homeGet")
                    .put("kind", "agenda"),
                resultResponse(),
            ),
        )
    }

    // ---- plain wording -------------------------------------------

    @Test
    fun everyKindNamesItsDataInPlainWords() {
        val expected = mapOf(
            "agenda" to "calendar events",
            "contacts" to "starred contacts",
            "frecency" to "all your apps in most-used order",
            "notifications" to "important notifications",
            "device" to "battery, storage and network",
            "clock" to "time and your next alarm",
        )
        for ((kind, phrase) in expected) {
            assertTrue(
                "$kind description",
                phrase in DikcizDataConsentPrompt
                    .dataDescription(resources, kind),
            )
            val overlay = DikcizDataConsentPrompt
                .overlayMessage(resources, "Clock and alarm", kind)
            assertTrue(overlay.startsWith("\"Clock and alarm\""))
            assertTrue("needs access to" in overlay)
            // The old cryptic wording is gone.
            assertFalse("projection" in overlay)
            assertFalse("Data surface settings" in overlay)
        }
    }

    @Test
    fun dialogExplainsBindingAndReconsent() {
        val request = DikcizDataConsentPrompt.Request(
            kind = "clock",
            widgetAddress = "1H1V-clock-alarm",
            widgetTitle = "Clock and alarm",
        )
        val message = DikcizDataConsentPrompt.dialogMessage(resources, request)
        assertTrue("1H1V-clock-alarm" in message)
        assertTrue("the time and your next alarm" in message)
        assertTrue("Editing the widget's source" in message)
        assertTrue("asked again" in message)
        assertTrue("revoke" in message)
        // Clock needs no enrolment/permission caveat.
        assertFalse("enrolment" in message)
        assertEquals(
            "Allow access to the time and your next alarm?",
            DikcizDataConsentPrompt.dialogTitle(resources, "clock"),
        )
    }

    @Test
    fun agendaAndContactsDialogsWarnAboutEnrolment() {
        for (kind in listOf("agenda", "contacts")) {
            val message = DikcizDataConsentPrompt.dialogMessage(
                resources,
                DikcizDataConsentPrompt.Request(
                    kind, "1H1V-widget", "Widget",
                ),
            )
            assertTrue(kind, "enrolment" in message)
            assertTrue(kind, "consent alone does not grant" in message)
        }
    }

    @Test
    fun blankTitleFallsBackToGenericLabel() {
        assertTrue(
            DikcizDataConsentPrompt
                .overlayMessage(resources, "  ", "device")
                .startsWith("\"This widget\""),
        )
        // A title of only control/format characters is blank too.
        assertTrue(
            DikcizDataConsentPrompt
                .overlayMessage(resources, "\u0000\u202E\n", "device")
                .startsWith("\"This widget\""),
        )
    }

    @Test
    fun displayTitleIsCappedAndCollapsed() {
        // Whitespace, control and bidi-format characters cannot
        // fake line breaks or reorder the quoted label.
        assertTrue(
            DikcizDataConsentPrompt
                .overlayMessage(
                    resources,
                    "Clock\n\t and\u0000\u202E  alarm   now",
                    "clock",
                )
                .startsWith("\"Clock and alarm now\""),
        )
        // A long title is capped at 70 chars with an ellipsis,
        // in both the overlay and the dialog.
        val longTitle = "a".repeat(200)
        val capped = "\"" + "a".repeat(69) + "…\""
        assertTrue(
            DikcizDataConsentPrompt
                .overlayMessage(resources, longTitle, "clock")
                .startsWith(capped),
        )
        assertTrue(
            DikcizDataConsentPrompt.dialogMessage(
                resources,
                DikcizDataConsentPrompt.Request(
                    "clock", "1H1V-clock-alarm", longTitle,
                ),
            ).startsWith(capped),
        )
        // A title at the cap is shown whole.
        val atCap = "b".repeat(70)
        assertTrue(
            DikcizDataConsentPrompt
                .overlayMessage(resources, atCap, "clock")
                .startsWith("\"$atCap\""),
        )
    }

    // ---- consent patch -------------------------------------------

    @Test
    fun consentPatchCarriesAddressAndKindOnly() {
        val patch = DikcizDataConsentPrompt.consentPatch(
            DikcizDataConsentPrompt.Request(
                "frecency", "2H1V-frecency-apps", "Frequent apps",
            ),
        )
        val entry = patch.getJSONArray("widgetConsents")
            .getJSONObject(0)
        assertEquals("2H1V-frecency-apps", entry.getString("widgetAddress"))
        assertEquals("frecency", entry.getString("kind"))
        assertTrue(entry.getBoolean("enabled"))
        // The source hash is captured on the phone by the
        // handler, never supplied by the prompt.
        assertFalse(entry.has("sourceHash"))
        assertEquals(3, entry.length())
    }

    @Test
    fun consentPatchAppliesThroughTheHandlerShape() {
        // The exact patch the dialog sends, applied the way
        // dataSurfaceUpdate applies it: consent lands bound to
        // the hash captured from the current widget source.
        val patch = DikcizDataConsentPrompt.consentPatch(
            DikcizDataConsentPrompt.Request(
                "clock", "1H1V-clock-alarm", "Clock and alarm",
            ),
        )
        val next = DikcizDataSurfaceCommands.applyPatch(
            DikcizDataSurface.State(),
            patch,
        ) { address ->
            if (address == "1H1V-clock-alarm") {
                "sha256:" + "a".repeat(64)
            } else {
                null
            }
        }
        val consent = next.consent("1H1V-clock-alarm", "clock")
        assertEquals(
            "sha256:" + "a".repeat(64),
            consent?.sourceHash,
        )
        // Consent for one kind/address covers nothing else.
        assertNull(next.consent("1H1V-clock-alarm", "device"))
        assertNull(next.consent("1H2V-clock-alarm", "clock"))
    }

    // ---- prompt state --------------------------------------------

    @Test
    fun stateQueuesKindsInFailureOrder() {
        val state = DikcizDataConsentPrompt.State()
        assertNull(state.current())
        assertTrue(state.onNoConsent("clock"))
        // Periodic refresh failing again does not re-render.
        assertFalse(state.onNoConsent("clock"))
        assertTrue(state.onNoConsent("device"))
        assertEquals("clock", state.current())
        assertTrue(state.onResolved("clock"))
        assertEquals("device", state.current())
        assertTrue(state.onResolved("device"))
        assertTrue(state.isEmpty())
        assertNull(state.current())
    }

    @Test
    fun notNowDismissesForThisViewOnly() {
        val state = DikcizDataConsentPrompt.State()
        state.onNoConsent("agenda")
        assertTrue(state.onDismiss("agenda"))
        assertNull(state.current())
        // The widget's periodic refresh must not nag again.
        assertFalse(state.onNoConsent("agenda"))
        assertNull(state.current())
        // A fresh view (reload/re-add) asks again.
        val fresh = DikcizDataConsentPrompt.State()
        assertTrue(fresh.onNoConsent("agenda"))
        assertEquals("agenda", fresh.current())
    }

    // ---- reload on grant -----------------------------------------
    //
    // Granting calendar/contacts never re-ran the widget's
    // projection read; focus return only rebuilt the asking
    // card over the stale unavailable result. The reload
    // decision is pure: domain step + enrolled + Granted
    // reloads, every other combination keeps the card.

    private fun nextStep(
        kind: String,
        reason: String,
    ): DikcizDataConsentPrompt.NextStep =
        DikcizDataConsentPrompt.NextStep(
            kind,
            reason,
            DikcizDataConsentPrompt.NextStepTarget.DataSurface,
        )

    @Test
    fun grantedPermissionReloadsAgendaAndContacts() {
        for (kind in listOf("agenda", "contacts")) {
            assertTrue(
                kind,
                DikcizDataConsentPrompt.shouldReloadOnGrant(
                    nextStep(kind, "permission_required"),
                    DikcizPermissionUx.GrantState.Granted,
                    enrolled = true,
                ),
            )
        }
    }

    @Test
    fun enrolmentStepReloadsWhenAlreadyGranted() {
        // Turn-on enrols first, then finds the permission
        // already granted: that path must reload too, or the
        // freshly enrolled domain is never read.
        for (kind in listOf("agenda", "contacts")) {
            assertTrue(
                kind,
                DikcizDataConsentPrompt.shouldReloadOnGrant(
                    nextStep(kind, "enrolment_required"),
                    DikcizPermissionUx.GrantState.Granted,
                    enrolled = true,
                ),
            )
        }
    }

    @Test
    fun grantedButNotEnrolledKeepsTheCard() {
        // Granted alone does not unblock enrolment: reloading
        // would clear the pending step and re-read into the
        // same enrolment_required unavailable. Both halves
        // (enrolled AND Granted) are required, for either
        // blocked reason.
        for (kind in listOf("agenda", "contacts")) {
            for (reason in listOf(
                "enrolment_required", "permission_required",
            )) {
                assertFalse(
                    "$kind/$reason",
                    DikcizDataConsentPrompt.shouldReloadOnGrant(
                        nextStep(kind, reason),
                        DikcizPermissionUx.GrantState.Granted,
                        enrolled = false,
                    ),
                )
            }
        }
    }

    @Test
    fun ungrantedStatesKeepTheCard() {
        for (kind in listOf("agenda", "contacts")) {
            for (reason in listOf(
                "permission_required", "enrolment_required",
            )) {
                for (state in listOf(
                    DikcizPermissionUx.GrantState.Askable,
                    DikcizPermissionUx.GrantState
                        .PermanentlyDenied,
                )) {
                    assertFalse(
                        "$kind/$reason/$state",
                        DikcizDataConsentPrompt
                            .shouldReloadOnGrant(
                                nextStep(kind, reason),
                                state,
                                enrolled = true,
                            ),
                    )
                }
            }
        }
    }

    @Test
    fun nonDomainAndMissingStepsNeverReload() {
        // A calendar/contacts grant does not unblock the
        // notification gate, and a non-domain kind does not
        // reload even with a domain-shaped reason.
        assertFalse(
            DikcizDataConsentPrompt.shouldReloadOnGrant(
                DikcizDataConsentPrompt.NextStep(
                    "notifications",
                    "notification_gate_disabled",
                    DikcizDataConsentPrompt.NextStepTarget
                        .Privileged,
                ),
                DikcizPermissionUx.GrantState.Granted,
                enrolled = true,
            ),
        )
        assertFalse(
            DikcizDataConsentPrompt.shouldReloadOnGrant(
                nextStep("clock", "permission_required"),
                DikcizPermissionUx.GrantState.Granted,
                enrolled = true,
            ),
        )
        // No pending step, or no known grant state: no reload.
        assertFalse(
            DikcizDataConsentPrompt.shouldReloadOnGrant(
                null,
                DikcizPermissionUx.GrantState.Granted,
                enrolled = true,
            ),
        )
        assertFalse(
            DikcizDataConsentPrompt.shouldReloadOnGrant(
                nextStep("agenda", "permission_required"),
                null,
                enrolled = true,
            ),
        )
    }

    @Test
    fun resolvedKindPromptsAgainWhenConsentSuspends() {
        // Consent granted, then the source is edited: the next
        // refusal must prompt again even if an earlier prompt
        // for the kind was dismissed in this view.
        val state = DikcizDataConsentPrompt.State()
        state.onNoConsent("contacts")
        state.onDismiss("contacts")
        state.onResolved("contacts")
        assertTrue(state.onNoConsent("contacts"))
        assertEquals("contacts", state.current())
    }
}
