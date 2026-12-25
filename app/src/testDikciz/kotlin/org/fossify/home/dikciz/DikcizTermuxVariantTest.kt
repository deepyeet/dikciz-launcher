package org.fossify.home.dikciz

import org.fossify.home.R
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
 * 0.92.0: Google Play Termux strips the RUN_COMMAND API (no
 * permission definition, no RunCommandService), so the grant
 * flow dead-ended — no dialog, no Settings toggle, pm grant
 * "Unknown permission" (verified live 2026-12-19). The
 * classifier, status detail, run error and Bridges checklist
 * must name the variant switch instead of grant advice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DikcizTermuxVariantTest {

    private val resources
        get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun googlePlayBuildHasNoRunCommandApi() {
        val api = DikcizBridges.classifyTermuxApi(
            installed = true,
            versionName = "googleplay.2026.10.09",
            permissionDefined = false,
            servicePresent = false,
        )
        assertEquals(
            DikcizBridges.TERMUX_VARIANT_GOOGLE_PLAY, api.variant,
        )
        assertFalse(api.runCommandApiAvailable)
        assertFalse(api.runCommandServicePresent)
        assertFalse(api.runCommandPermissionDefined)
        assertTrue(api.detail.contains("Google Play Termux"))
        assertTrue(api.detail.contains("nothing to grant"))
        assertTrue(api.detail.contains("F-Droid or GitHub"))
        // Variant-switch caveats ride along everywhere.
        assertTrue(api.detail.contains("different signer"))
        assertTrue(api.detail.contains("back up your Termux home"))
        assertTrue(api.detail.contains("matching plugins"))
        assertTrue(api.detail.contains("SSH route"))
        // Never grant advice for a nonexistent permission.
        assertFalse(api.detail.contains("pm grant"))
        assertFalse(api.detail.contains("Grant Termux permission"))
    }

    @Test
    fun fdroidBuildHasRunCommandApi() {
        val api = DikcizBridges.classifyTermuxApi(
            installed = true,
            versionName = "0.118.0",
            permissionDefined = true,
            servicePresent = true,
        )
        assertEquals(
            DikcizBridges.TERMUX_VARIANT_RUN_COMMAND, api.variant,
        )
        assertTrue(api.runCommandApiAvailable)
        assertTrue(api.runCommandServicePresent)
        assertTrue(api.runCommandPermissionDefined)
    }

    @Test
    fun permissionWithoutServiceIsUnavailable() {
        val api = DikcizBridges.classifyTermuxApi(
            installed = true,
            versionName = "0.118.0",
            permissionDefined = true,
            servicePresent = false,
        )
        assertEquals(
            DikcizBridges.TERMUX_VARIANT_RUN_COMMAND, api.variant,
        )
        assertFalse(api.runCommandApiAvailable)
        assertTrue(api.detail.contains("no RunCommandService"))
        assertTrue(api.detail.contains("F-Droid or GitHub"))
    }

    @Test
    fun unknownBuildWithoutPermissionIsUnavailable() {
        val api = DikcizBridges.classifyTermuxApi(
            installed = true,
            versionName = "1.0",
            permissionDefined = false,
            servicePresent = true,
        )
        assertEquals(
            DikcizBridges.TERMUX_VARIANT_UNKNOWN_NO_RUN_COMMAND,
            api.variant,
        )
        assertFalse(api.runCommandApiAvailable)
        assertTrue(api.detail.contains("nothing to grant"))
        assertFalse(api.detail.contains("pm grant"))
    }

    @Test
    fun notInstalledAndFuturePlayBuild() {
        val absent = DikcizBridges.classifyTermuxApi(
            installed = false,
            versionName = null,
            permissionDefined = false,
            servicePresent = false,
        )
        assertEquals(
            DikcizBridges.TERMUX_VARIANT_NOT_INSTALLED,
            absent.variant,
        )
        assertFalse(absent.runCommandApiAvailable)
        // A Play build that restores the API keeps the normal
        // grant flow: variant is google_play, API available.
        val restored = DikcizBridges.classifyTermuxApi(
            installed = true,
            versionName = "googleplay.2027.01.01",
            permissionDefined = true,
            servicePresent = true,
        )
        assertEquals(
            DikcizBridges.TERMUX_VARIANT_GOOGLE_PLAY,
            restored.variant,
        )
        assertTrue(restored.runCommandApiAvailable)
    }

    @Test
    fun bridgesChecklistExplainsPlayBuildInPlace() {
        val api = DikcizBridges.classifyTermuxApi(
            installed = true,
            versionName = "googleplay.2026.10.09",
            permissionDefined = false,
            servicePresent = false,
        )
        val row = DikcizBridgeUx.row(
            resources,
            DikcizBridgeUx.Input(
                termuxEnabled = true,
                termuxInstalled = true,
                termuxPermissionGranted = false,
                termuxRunCommandApiAvailable =
                    api.runCommandApiAvailable,
                termuxVariant = api.variant,
                termuxApiDetail = api.detail,
            ),
            "termux",
        )
        // Echo test explains in place, with the real fix.
        assertTrue(
            row.test.blockedReason!!.contains("Google Play"),
        )
        assertTrue(
            row.test.blockedReason!!.contains("F-Droid"),
        )
        assertFalse(
            row.test.blockedReason!!.contains("pm grant"),
        )
        // Checklist: API line Missing with the reason; no
        // futile permission-grant line or route text.
        val checklist = row.checklistText(resources)
        assertTrue(
            checklist.contains(
                "Missing: Termux build with RUN_COMMAND API",
            ),
        )
        assertTrue(checklist.contains("nothing to grant"))
        assertFalse(
            checklist.contains(
                "RUN_COMMAND permission granted to Frecency",
            ),
        )
        assertFalse(checklist.contains("pm grant"))
        assertFalse(
            checklist.contains(
                resources.getString(R.string.dikciz_termux_permission_route),
            ),
        )
    }

    @Test
    fun apiPresentKeepsExistingGrantFlow() {
        val ungranted = DikcizBridgeUx.row(
            resources,
            DikcizBridgeUx.Input(
                termuxEnabled = true,
                termuxInstalled = true,
                termuxPermissionGranted = false,
                termuxRunCommandApiAvailable = true,
                termuxVariant =
                    DikcizBridges.TERMUX_VARIANT_RUN_COMMAND,
            ),
            "termux",
        )
        assertTrue(
            ungranted.test.blockedReason!!
                .contains("cannot grant it from its own UI"),
        )
        assertTrue(
            ungranted.checklistText(resources).contains(
                "Done: Termux build with RUN_COMMAND API",
            ),
        )
        assertTrue(
            ungranted.checklistText(resources).contains(
                "Missing: RUN_COMMAND permission granted",
            ),
        )
        val ready = DikcizBridgeUx.row(
            resources,
            DikcizBridgeUx.Input(
                termuxEnabled = true,
                termuxInstalled = true,
                termuxPermissionGranted = true,
                termuxRunCommandApiAvailable = true,
                termuxVariant =
                    DikcizBridges.TERMUX_VARIANT_RUN_COMMAND,
            ),
            "termux",
        )
        assertNull(ready.test.blockedReason)
    }
}
