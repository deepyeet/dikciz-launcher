package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DikcizTsnetNodeTest {
    @Test
    fun defaultsAreDisabledWithTaggedIdentity() {
        val config = DikcizTsnetNode.Config()
        assertFalse(config.enabled)
        assertEquals("frecency", config.hostname)
        assertEquals("tag:frecency", config.tags)
    }

    @Test
    fun hostnameMustBeADnsLabel() {
        assertTrue(DikcizTsnetNode.isValidHostname("frecency"))
        assertTrue(DikcizTsnetNode.isValidHostname("frecency-2"))
        assertFalse(DikcizTsnetNode.isValidHostname(""))
        assertFalse(DikcizTsnetNode.isValidHostname("-frecency"))
        assertFalse(DikcizTsnetNode.isValidHostname("frecency-"))
        assertFalse(DikcizTsnetNode.isValidHostname("Frecency"))
        assertFalse(DikcizTsnetNode.isValidHostname("frecency.example"))
        assertFalse(DikcizTsnetNode.isValidHostname("a".repeat(64)))
    }

    @Test
    fun tagsMustBeAclTags() {
        assertTrue(DikcizTsnetNode.isValidTags("tag:frecency"))
        assertTrue(DikcizTsnetNode.isValidTags("tag:frecency, tag:phone"))
        assertFalse(DikcizTsnetNode.isValidTags(""))
        assertFalse(DikcizTsnetNode.isValidTags("frecency"))
        assertFalse(DikcizTsnetNode.isValidTags("tag:"))
        assertFalse(DikcizTsnetNode.isValidTags("tag:Frecency"))
        assertFalse(DikcizTsnetNode.isValidTags("tag:frecency,"))
    }

    @Test
    fun configParseIsStrictAndFailsClosed() {
        val valid = DikcizTsnetNode.parseConfig(
            JSONObject("""{"enabled":true,"hostname":"frecency-2","tags":"tag:frecency"}"""),
        )
        assertTrue(valid.enabled)
        assertEquals("frecency-2", valid.hostname)

        // Missing fields default, still disabled.
        assertFalse(DikcizTsnetNode.parseConfig(JSONObject("{}")).enabled)

        // No coercion, no unknown keys, no per-field fallback while
        // enabled: any malformed record is disabled with defaults.
        for (raw in listOf(
            """{"enabled":"true"}""",
            """{"enabled":true,"authKey":"tskey-auth-x"}""",
            """{"enabled":true,"hostname":"Frecency"}""",
            """{"enabled":true,"hostname":42}""",
            """{"enabled":true,"tags":"frecency"}""",
            """{"enabled":true,"tags":""}""",
        )) {
            val parsed = DikcizTsnetNode.parseConfig(JSONObject(raw))
            assertFalse(raw, parsed.enabled)
            assertEquals(raw, "frecency", parsed.hostname)
            assertEquals(raw, "tag:frecency", parsed.tags)
        }
    }
}
