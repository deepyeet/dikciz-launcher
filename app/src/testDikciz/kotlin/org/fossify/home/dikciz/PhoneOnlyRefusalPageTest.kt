package org.fossify.home.dikciz

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * D29-12: a refusal that only the phone can lift says which
 * Settings page to open, by the names the pages really carry.
 */
@RunWith(RobolectricTestRunner::class)
class PhoneOnlyRefusalPageTest {

    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    private val ownerToken = DikcizActor.token(
        DikcizRemoteAccess("aaaaaaaaaaaaaaaa", "owner", setOf("owner")) { true },
    )

    @Before
    fun setUp() {
        DikcizRuntimeState.safeMode = false
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
    }

    private fun page(rowTitle: Int): String = listOf(
        "Frecency Settings",
        context.getString(R.string.dikciz_settings_screen_power),
        context.getString(rowTitle),
    ).joinToString(", ")

    private fun refused(type: String, request: JSONObject, expected: String) {
        try {
            DikcizActorPipeline.requireCommand(ownerToken, type, request, recordAudit = false)
            fail("$type $request was not refused")
        } catch (failure: DikcizAutomationRequestException) {
            assertTrue("${failure.message} does not name $expected", failure.message.orEmpty().contains(expected))
        }
    }

    private fun patch(patch: JSONObject) = JSONObject().put("patch", patch)

    private fun enabled() = JSONObject().put("enabled", true)

    @Test
    fun `gate flips and reaffirmation name the privileged page`() {
        val expected = page(R.string.dikciz_settings_row_privileged)
        for (gate in listOf("accessibility", "notification", "shizuku")) {
            refused("privilegedUpdate", patch(JSONObject().put(gate, enabled())), expected)
        }
        refused("privilegedUpdate", patch(JSONObject().put("reaffirmHolders", JSONArray().put("token:a"))), expected)
    }

    @Test
    fun `bridge enablement and the Tasker write gate name the bridges page`() {
        val expected = page(R.string.dikciz_settings_row_bridges)
        refused("bridgesUpdate", patch(JSONObject().put("termux", enabled())), expected)
        refused(
            "bridgesUpdate",
            patch(JSONObject().put("tasker", JSONObject().put("writePrefix", "x"))),
            expected,
        )
        refused(
            "bridgesUpdate",
            patch(JSONObject().put("tasker", JSONObject().put("writeEnabled", true))),
            expected,
        )
    }

    @Test
    fun `data surface, tsnet enrolment and policy confirmation name their pages`() {
        refused(
            "dataSurfaceUpdate",
            patch(JSONObject().put("reset", true)),
            page(R.string.dikciz_settings_row_data_surface),
        )
        refused("tsnetSet", enabled(), page(R.string.dikciz_settings_row_tsnet))
        refused(
            "policyConfirm",
            JSONObject().put("confirmationId", "c").put("decision", "approve"),
            page(R.string.dikciz_settings_row_policy),
        )
    }
}
