package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Test

/** Icon size bucketing: surfaces share cache entries. */
class DikcizAppIconTest {

    @Test
    fun encodedSizesBucket() {
        assertEquals(64, DikcizAppIcon.bucketSize(48))
        assertEquals(64, DikcizAppIcon.bucketSize(64))
        assertEquals(96, DikcizAppIcon.bucketSize(88))
        assertEquals(96, DikcizAppIcon.bucketSize(96))
        assertEquals(128, DikcizAppIcon.bucketSize(97))
        assertEquals(128, DikcizAppIcon.bucketSize(128))
    }

    // PL-3.1: native icons render at the exact size,
    // no bucketing (see Pl3IconsTextTest).
}
