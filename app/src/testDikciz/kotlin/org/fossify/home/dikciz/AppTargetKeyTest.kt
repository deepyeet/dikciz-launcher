package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTargetKeyTest {
    @Test
    fun personalSerializesBareForBackwardCompat() {
        val key = AppTargetKey.parse("com.example.app/.MainActivity")!!
        assertEquals(0L, key.userSerialNumber)
        assertFalse(key.isWorkProfile)
        assertEquals("com.example.app/.MainActivity", key.serializedKey())
        assertEquals("com.example.app", key.packageName)
    }

    @Test
    fun workProfileRoundTripsWithSerialSuffix() {
        val key = AppTargetKey.parse("com.example.app/com.example.app.Main#u10")!!
        assertEquals(10L, key.userSerialNumber)
        assertTrue(key.isWorkProfile)
        assertEquals(
            "com.example.app/com.example.app.Main#u10",
            key.serializedKey(),
        )
        assertEquals(key, AppTargetKey.parse(key.serializedKey()))
    }

    @Test
    fun personalActualSerialCanonicalizesToZero() {
        // Whatever serial Android gave the owner profile, stored
        // personal keys stay bare.
        assertEquals(0L, AppTargetKey.canonicalSerial(7L, 7L))
        assertEquals(10L, AppTargetKey.canonicalSerial(10L, 7L))
    }

    @Test
    fun invalidStringsAreRejectedNotGuessed() {
        for (raw in listOf(
            "", "  ", "no-slash", "/.Main", "com.example/",
            "com.example/.Main#u0", "com.example/.Main#u-1",
            "com.example/.Main#ux", "com.example/.Main#u",
            "com.example/.Main#other", "1bad.pkg/.Main",
            "com.example/.Main/extra", "com.example/.Main#u99999999999999999999",
        )) {
            assertNull(raw, AppTargetKey.parse(raw))
        }
    }

    @Test
    fun hiddenMatchingCoversBareAndProfileForms() {
        val work = AppTargetKey.parse("com.example.app/.Main#u10")!!
        val personal = AppTargetKey.parse("com.example.app/.Main")!!
        // Bare package hides every profile (E6 default).
        assertTrue(work.isHiddenBy(setOf("com.example.app")))
        assertTrue(personal.isHiddenBy(setOf("com.example.app")))
        // Profile-scoped entry hides only that profile.
        assertTrue(work.isHiddenBy(setOf("com.example.app#u10")))
        assertFalse(personal.isHiddenBy(setOf("com.example.app#u10")))
        assertFalse(work.isHiddenBy(setOf("com.other.app")))
    }
}
