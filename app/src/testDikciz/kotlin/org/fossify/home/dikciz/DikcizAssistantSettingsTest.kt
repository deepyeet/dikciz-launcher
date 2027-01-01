package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** G9: launcher.assistant codec and send-mode resolution. */
@RunWith(RobolectricTestRunner::class)
class DikcizAssistantSettingsTest {

    @Test
    fun absentNamespaceIsTheDefault() {
        val parsed = DikcizAssistantCodec.parseOptional(
            JSONObject(), "launcher",
        )
        assertTrue(parsed.isDefault)
        assertEquals(
            DikcizAssistantMode.DefaultMuse,
            DikcizAssistantChoice.mode(parsed, museInstalled = true),
        )
        assertEquals(
            DikcizAssistantMode.Chooser,
            DikcizAssistantChoice.mode(parsed, museInstalled = false),
        )
    }

    @Test
    fun chosenComponentRoundTripsAndWins() {
        val launcher = JSONObject().put(
            "assistant",
            JSONObject()
                .put("version", 1)
                .put("component", "com.example.chat/.ShareActivity"),
        )
        val parsed = DikcizAssistantCodec.parseOptional(
            launcher, "launcher",
        )
        assertEquals(
            "com.example.chat",
            parsed.componentName()?.packageName,
        )
        assertEquals(
            DikcizAssistantMode.Chosen,
            DikcizAssistantChoice.mode(parsed, museInstalled = true),
        )
        assertEquals(
            DikcizAssistantMode.Chosen,
            DikcizAssistantChoice.mode(parsed, museInstalled = false),
        )
        val written = with(DikcizAssistantCodec) { parsed.toJson() }
        assertEquals(1, written.getInt("version"))
        assertEquals(
            "com.example.chat/.ShareActivity",
            written.getString("component"),
        )
    }

    @Test
    fun strictShapeAndOwnPackageRefused() {
        for (document in listOf(
            JSONObject().put("version", 1).put("extra", true),
            JSONObject().put("version", 2),
            JSONObject().put("version", 1).put("component", 7),
            JSONObject().put("version", 1)
                .put("component", "not a component"),
            JSONObject().put("version", 1).put(
                "component",
                FrecencyPackages.FUTURE + "/.Main",
            ),
        )) {
            try {
                DikcizAssistantCodec.parseOptional(
                    JSONObject().put("assistant", document),
                    "launcher",
                )
                fail("accepted $document")
            // detekt: expected refusal for a malformed assistant document
            } catch (expected: HomeConfigException) {
                // strict namespace: quarantine, never guess
            }
        }
    }

    @Test
    fun archiveProtectionStaysWithTheFixedPackage() {
        // G9: a chosen assistant inherits no protection.
        val protected = DikcizAppArchive.protectedPackages(
            FrecencyPackages.FUTURE_DEBUG, emptySet(),
        )
        assertTrue(DikcizBridges.MUSE_PACKAGE in protected)
        assertTrue("com.example.chat" !in protected)
    }
}
