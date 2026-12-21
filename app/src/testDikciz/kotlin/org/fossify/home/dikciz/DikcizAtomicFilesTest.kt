package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Review B2: atomic-write temps are unpredictable, recognisable
 * by every directory consumer (including pre-fix nanoTime
 * orphans), cleaned up once certainly orphaned, and never left
 * behind by a completed write.
 */
class DikcizAtomicFilesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun writeReplacesContentAndLeavesNoTemporary() {
        val directory = temporary.newFolder("pkg")
        val target = File(directory, "script.js")
        DikcizAtomicFiles.write(target, "one".toByteArray())
        DikcizAtomicFiles.write(target, "two-two".toByteArray())
        assertEquals("two-two", target.readText())
        assertEquals(
            listOf("script.js"),
            directory.listFiles().orEmpty().map { it.name },
        )
    }

    @Test
    fun temporaryPredicateCoversCurrentLegacyAndDisplacedNames() {
        assertTrue(
            DikcizAtomicFiles.isTemporaryName(
                "script.js.tmp-123456789",
            ),
        )
        assertTrue(
            DikcizAtomicFiles.isTemporaryName(
                "script.js.tmp-" +
                    "123e4567-e89b-12d3-a456-426614174000",
            ),
        )
        assertTrue(
            DikcizAtomicFiles.isTemporaryName(
                "script.js.tmp-old-" +
                    "123e4567-e89b-12d3-a456-426614174000",
            ),
        )
        assertFalse(DikcizAtomicFiles.isTemporaryName("script.js"))
        assertFalse(
            DikcizAtomicFiles.isTemporaryName("notes.tmp-draft"),
        )
        assertFalse(
            DikcizAtomicFiles.isTemporaryName("script.js.bak"),
        )
    }

    @Test
    fun cleanupDeletesOnlyCertainOrphans() {
        val directory = temporary.newFolder("pkg")
        val now = System.currentTimeMillis()
        val orphan = File(directory, "script.js.tmp-987654321")
            .apply {
                writeText("orphan")
                setLastModified(
                    now - DikcizAtomicFiles
                        .ORPHAN_CLEANUP_AGE_MILLISECONDS - 1000,
                )
            }
        val live = File(
            directory,
            "style.css.tmp-123e4567-e89b-12d3-a456-426614174000",
        ).apply { writeText("in flight") }
        val real = File(directory, "script.js")
            .apply {
                writeText("real")
                setLastModified(now - 86_400_000)
            }

        DikcizAtomicFiles.cleanupOrphanedTemporaries(directory, now)

        assertFalse(orphan.exists())
        assertTrue(live.exists())
        assertTrue(real.exists())
    }
}
