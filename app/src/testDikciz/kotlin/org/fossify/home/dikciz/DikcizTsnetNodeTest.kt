package org.fossify.home.dikciz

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
}
