package org.fossify.home.dikciz

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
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
        DikcizPrivileged.resetForTest()
        DikcizBridges.resetForTest()
        DikcizDataSurface.resetForTest()
        DikcizRuntimeState.safeMode = null
    }

    private fun page(rowTitle: Int): String = listOf(
        "Frecency Settings",
        context.getString(R.string.dikciz_settings_screen_power),
        context.getString(rowTitle),
    ).joinToString(", ")

    private fun parityKeys(): JSONObject {
        val stream = javaClass.getResourceAsStream("/settings-mcp-parity-v1.json")
            ?: error("settings-mcp-parity-v1.json missing from test resources")
        return JSONObject(stream.bufferedReader().use { it.readText() }).getJSONObject("keys")
    }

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

    @Test
    fun `power mode refusal and string name Power and automation`() {
        val expected = listOf(
            "Frecency Settings",
            context.getString(R.string.dikciz_settings_screen_power),
        ).joinToString(", ")
        assertTrue(
            "${DikcizPowerMode.OFF_MESSAGE} does not name $expected",
            DikcizPowerMode.OFF_MESSAGE.contains(expected),
        )
        val uiRefusal = context.getString(R.string.dikciz_power_off_refusal)
        assertTrue(
            "$uiRefusal does not name $expected",
            uiRefusal.contains(expected),
        )
        try {
            DikcizPowerMode.refuse()
            fail("PowerMode.refuse did not throw")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(DikcizPowerMode.ERROR_OFF, failure.code)
            assertTrue(
                "${failure.message} does not name $expected",
                failure.message.orEmpty().contains(expected),
            )
        }
    }

    @Test
    fun `parity table pages match real titles for learned reset and token lifecycle`() {
        val keys = parityKeys()
        val expectedLearned = listOf(
            "Frecency Settings",
            context.getString(R.string.dikciz_settings_screen_search),
            context.getString(R.string.dikciz_settings_screen_learned),
        ).joinToString(", ")
        assertEquals(
            expectedLearned,
            keys.getJSONObject("learned.reset").getString("page"),
        )
        val expectedLifecycle = page(R.string.dikciz_settings_row_lifecycle)
        for (key in listOf("lifecycle.tokenPolicy", "lifecycle.reaffirmHolders", "lifecycle.reset")) {
            assertTrue("missing parity key $key", keys.has(key))
            assertEquals(
                expectedLifecycle,
                keys.getJSONObject(key).getString("page"),
            )
        }
    }

    @Test
    fun `corrupt privileged and bridge refusals name their phone-only pages`() {
        fun assertCorruptNamesPage(expectedCode: String, expectedPage: String, block: () -> Unit) {
            try {
                block()
                fail("expected $expectedCode naming $expectedPage")
            } catch (failure: DikcizAutomationRequestException) {
                assertEquals(expectedCode, failure.code)
                assertTrue(
                    "${failure.message} does not name $expectedPage",
                    failure.message.orEmpty().contains(expectedPage),
                )
            }
        }

        DikcizPrivileged.installCorruptForTest()
        val privilegedPage = page(R.string.dikciz_settings_row_privileged)
        assertCorruptNamesPage(DikcizPrivileged.ERROR_CORRUPT, privilegedPage) {
            DikcizPrivilegedCommands.execute(
                context,
                DikcizPrivileged.TYPE_UPDATE,
                patch(JSONObject().put("notificationPolicy", JSONObject().put("defaultMode", "metadata"))),
                ownerToken,
            )
        }
        assertCorruptNamesPage(DikcizPrivileged.ERROR_CORRUPT, privilegedPage) {
            DikcizPrivileged.requireAccessibility(ownerToken)
        }

        DikcizBridges.installCorruptForTest()
        val bridgesPage = page(R.string.dikciz_settings_row_bridges)
        assertCorruptNamesPage(DikcizBridges.ERROR_CORRUPT, bridgesPage) {
            DikcizBridgeCommands.execute(
                context,
                DikcizBridges.TYPE_UPDATE,
                patch(JSONObject().put("muse", JSONObject().put("deepLinkTemplate", ""))),
                ownerToken,
            )
        }
        assertCorruptNamesPage(DikcizBridges.ERROR_CORRUPT, bridgesPage) {
            DikcizBridges.requireBridge(ownerToken, DikcizBridges.BRIDGE_MUSE)
        }
        assertCorruptNamesPage(DikcizBridges.ERROR_CORRUPT, bridgesPage) {
            DikcizBridges.requireTaskerWriteGate()
        }

        DikcizDataSurface.installCorruptForTest()
        val dataSurfacePage = page(R.string.dikciz_settings_row_data_surface)
        assertCorruptNamesPage(DikcizDataSurface.ERROR_CORRUPT, dataSurfacePage) {
            DikcizDataSurfaceCommands.execute(
                context,
                DikcizDataSurface.TYPE_UPDATE,
                patch(JSONObject().put("fileIndex", JSONObject().put("maximumFiles", 100))),
                ownerToken,
            )
        }
    }
}
