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

    @Test
    fun nativeSizesBucket() {
        assertEquals(64, DikcizAppIconCache.bucketSize(47))
        assertEquals(128, DikcizAppIconCache.bucketSize(125))
        assertEquals(192, DikcizAppIconCache.bucketSize(150))
        assertEquals(384, DikcizAppIconCache.bucketSize(300))
    }
}
