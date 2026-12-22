package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

    @Test
    fun ofRejectsSerializedKeySuffix() {
        // N8c: silently overriding #u10 with serial 0 would flip
        // a work key to personal.
        try {
            AppTargetKey.of("com.example.app/.Main#u10", 0L)
            fail("expected IllegalArgumentException")
        } catch (exception: IllegalArgumentException) {
            assertTrue(exception.message!!.contains("parse()"))
        }
    }

    @Test
    fun ofRejectsNegativeSerial() {
        try {
            AppTargetKey.of("com.example.app/.Main", -1L)
            fail("expected IllegalArgumentException")
        } catch (exception: IllegalArgumentException) {
            assertTrue(exception.message!!.contains(">= 0"))
        }
        // Bare personal key still byte-identical.
        assertEquals(
            "com.example.app/.Main",
            AppTargetKey.of("com.example.app/.Main", 0L)
                ?.serializedKey(),
        )
    }

    @Test
    fun hiddenMatchingCanonicalizesLeadingZeroSerials() {
        // N8d: #u010 matches work 10 only; #u00 matches
        // personal 0 only (never widened to bare); bare hides
        // both; malformed entries do not crash or match.
        val work = AppTargetKey.parse("com.example.app/.Main#u10")!!
        val personal = AppTargetKey.parse("com.example.app/.Main")!!
        assertTrue(work.isHiddenBy(setOf("com.example.app#u010")))
        assertFalse(personal.isHiddenBy(setOf("com.example.app#u010")))
        assertTrue(personal.isHiddenBy(setOf("com.example.app#u00")))
        assertFalse(work.isHiddenBy(setOf("com.example.app#u00")))
        assertTrue(work.isHiddenBy(setOf("com.example.app")))
        assertTrue(personal.isHiddenBy(setOf("com.example.app")))
        assertFalse(work.isHiddenBy(setOf("com.example.app#uabc")))
        assertFalse(personal.isHiddenBy(setOf("com.example.app#u-1")))
        assertEquals(
            "com.example.app#u10",
            AppTargetKey.canonicalizeHiddenEntry(
                "com.example.app#u010",
            ),
        )
        assertEquals(
            "com.example.app",
            AppTargetKey.canonicalizeHiddenEntry("com.example.app"),
        )
        assertEquals(
            "com.example.app#uabc",
            AppTargetKey.canonicalizeHiddenEntry(
                "com.example.app#uabc",
            ),
        )
    }

    @Test
    fun canonicalSerialOrNullFailsClosed() {
        // N6: unresolved/negative non-personal serial is null,
        // never aliased to personal 0.
        assertNull(AppTargetKey.canonicalSerialOrNull(null, 0L))
        assertNull(AppTargetKey.canonicalSerialOrNull(-1L, 0L))
        assertEquals(
            0L, AppTargetKey.canonicalSerialOrNull(7L, 7L),
        )
        assertEquals(
            10L, AppTargetKey.canonicalSerialOrNull(10L, 7L),
        )
        assertEquals(
            10L, AppTargetKey.canonicalSerialOrNull(10L, null),
        )
    }
}
