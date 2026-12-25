package org.fossify.home.dikciz

import android.content.ComponentName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** PL-2.5 own names + PL-2.6 work-copy entries. */
class AppNamesWorkCopyTest {
    private fun app(serial: Long = 0L) = DikcizLaunchableApp(
        label = "Aurora Notes",
        component = ComponentName(
            "example.aurora", "example.aurora.Main",
        ),
        packageName = "example.aurora",
        componentString = "example.aurora/example.aurora.Main",
        userSerialNumber = serial,
    )

    @Test
    fun noNamesLeavesCatalogueUntouched() {
        val apps = listOf(app(), app(10L))
        assertSame(apps, DikcizAppNamesCodec.apply(apps, emptyMap()))
    }

    @Test
    fun ownNameAppliesToOneCopyOnly() {
        val workKey = app(10L).targetKey().serializedKey()
        val renamed = DikcizAppNamesCodec.apply(
            listOf(app(), app(10L)),
            mapOf(workKey to "Work Notes"),
        )
        assertEquals("Aurora Notes", renamed[0].label)
        assertNull(renamed[0].originalLabel)
        assertEquals("Work Notes", renamed[1].label)
        assertEquals("Aurora Notes", renamed[1].originalLabel)
    }

    @Test
    fun normalizeTrimsCapsAndClears() {
        assertNull(DikcizAppNamesCodec.normalize("   "))
        assertEquals("Notes", DikcizAppNamesCodec.normalize(" Notes "))
        assertEquals(
            40,
            DikcizAppNamesCodec.normalize("x".repeat(80))?.length,
        )
    }

    @Test
    fun oldPackageEntryHidesBothCopies() {
        val config = DikcizFrecencyConfiguration(
            hidden = listOf("example.aurora"),
            dontLearn = listOf("example.aurora"),
            demotions = mapOf("example.aurora" to 0.25),
        )
        assertTrue(config.isHidden(app().targetKey()))
        assertTrue(config.isHidden(app(10L).targetKey()))
        assertTrue(config.isDontLearn(app(10L).targetKey()))
        assertEquals(0.25, config.demotionFor(app(10L).targetKey()), 0.0)
    }

    @Test
    fun newWorkEntryHidesOnlyWorkCopy() {
        val workKey = app(10L).targetKey().serializedKey()
        val config = DikcizFrecencyConfiguration(
            hidden = listOf(workKey),
            archived = listOf(
                DikcizArchivedApp(workKey, 1L),
            ),
            dontLearn = listOf(workKey),
            demotions = mapOf(workKey to 0.25),
        )
        assertFalse(config.isHidden(app().targetKey()))
        assertTrue(config.isHidden(app(10L).targetKey()))
        assertTrue(config.isArchived(app(10L).targetKey()))
        assertFalse(config.isDontLearn(app().targetKey()))
        assertEquals(1.0, config.demotionFor(app().targetKey()), 0.0)
        // Package-level redaction still covers the package.
        assertTrue("example.aurora" in config.hiddenPackages)
        assertTrue("example.aurora" in config.dontLearnPackages)
    }

    @Test
    fun newPersonalEntryHidesOnlyPersonalCopy() {
        // PL-2 review S2: a new personal entry was the
        // bare package, which also hid the work copy.
        val personalKey = frecencyKeyFor(app().targetKey())
        assertEquals("example.aurora#u0", personalKey)
        val config = DikcizFrecencyConfiguration(
            hidden = listOf(personalKey),
            dontLearn = listOf(personalKey),
            demotions = mapOf(personalKey to 0.25),
        )
        assertTrue(config.isHidden(app().targetKey()))
        assertFalse(config.isHidden(app(10L).targetKey()))
        assertFalse(config.isDontLearn(app(10L).targetKey()))
        assertEquals(1.0, config.demotionFor(app(10L).targetKey()), 0.0)
        assertEquals(
            0.25, config.demotionFor(app().targetKey()), 0.0,
        )
    }

    @Test
    fun pinAndMembershipEntriesNameOneCopy() {
        val personal = app().targetKey()
        val work = app(10L).targetKey()
        // Bare component pin is the personal copy only.
        assertTrue(pinEntryMatches(personal.serializedKey(), personal))
        assertFalse(pinEntryMatches(personal.serializedKey(), work))
        assertTrue(pinEntryMatches(work.serializedKey(), work))
        // Old bare package pin still applies to both.
        assertTrue(pinEntryMatches("example.aurora", work))
        assertFalse(
            membershipEntryMatches(personal.serializedKey(), work),
        )
        assertTrue(
            membershipEntryMatches(work.serializedKey(), work),
        )
    }

    @Test
    fun removingOneCopyKeepsSharedEntryForOther() {
        val personal = app().targetKey()
        val work = app(10L).targetKey()
        assertEquals(
            listOf(work.serializedKey()),
            entriesAfterRemoving(
                listOf("example.aurora"), personal,
                listOf(work), ::frecencyEntryMatches,
                ::frecencyKeyFor,
            ).map {
                // frecency key of work is its serialized key
                it
            },
        )
        assertEquals(
            listOf("example.aurora#u0"),
            entriesAfterRemoving(
                listOf("example.aurora"), work,
                listOf(personal), ::frecencyEntryMatches,
                ::frecencyKeyFor,
            ),
        )
        assertEquals(
            emptyList<String>(),
            entriesAfterRemoving(
                listOf(work.serializedKey()), work,
                listOf(personal), ::frecencyEntryMatches,
                ::frecencyKeyFor,
            ),
        )
    }

    @Test
    fun categoryHoldsBothCopies() {
        val personal = app().targetKey().serializedKey()
        val work = app(10L).targetKey().serializedKey()
        val category = DikcizAppCategory(
            id = "notes", title = "Notes",
            components = listOf(personal, work),
        )
        // Serialized work member validates (was rejected
        // by the component pattern) and both copies are
        // distinct members.
        DikcizCategoriesCodec.validateCategory(category, "test")
        assertEquals(setOf(personal, work), category.memberKeys)
        val moved = DikcizCategories.moved(
            listOf(category), work, "notes", null,
        )
        assertEquals(
            listOf(personal), moved?.single()?.components,
        )
    }

    @Test
    fun workKeysValidate() {
        val workKey = app(10L).targetKey().serializedKey()
        DikcizFrecencyCodec.validate(
            DikcizFrecencyConfiguration(
                pins = listOf(workKey),
                hidden = listOf(workKey),
                dontLearn = listOf(workKey),
                demotions = mapOf(workKey to 0.5),
                archived = listOf(DikcizArchivedApp(workKey, 1L)),
            ),
            "test",
        )
    }
}
