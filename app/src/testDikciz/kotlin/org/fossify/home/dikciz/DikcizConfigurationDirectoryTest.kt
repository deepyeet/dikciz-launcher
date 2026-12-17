package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The display name is Frecency, but on-disk state lives under
 * /sdcard/Dikciz. Renaming the directory orphans the existing home,
 * backups, custom apps, assistant library and the credential deny-list
 * path (which derives from this constant), so pin the value.
 */
class DikcizConfigurationDirectoryTest {
    @Test
    fun configurationDirectoryKeepsLegacyDikcizName() {
        assertEquals("Dikciz", HomeConfigStore.CONFIGURATION_DIRECTORY_NAME)
    }
}
