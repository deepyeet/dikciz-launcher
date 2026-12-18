package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * On-disk state lives under /sdcard/Frecency since 0.53.0. A legacy
 * /sdcard/Dikciz tree is renamed in place when Frecency is absent,
 * read as a fallback when the rename fails, and left untouched
 * (conflict surfaced) when both exist. Pin both names.
 */
class DikcizConfigurationDirectoryTest {
    @Test
    fun configurationDirectoryIsFrecencyWithDikcizLegacyFallback() {
        assertEquals("Frecency", HomeConfigStore.CONFIGURATION_DIRECTORY_NAME)
        assertEquals("Dikciz", HomeConfigStore.LEGACY_CONFIGURATION_DIRECTORY_NAME)
    }
}
