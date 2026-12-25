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
