package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.96.0 tranche regressions: Skills/agents/rules library
 * removed (Control link, Operations library section, editor,
 * bundled guides, assistantLibrary* tools) and every diagnostic
 * surface merged under Settings > Diagnostics. The assistant
 * button still launches Muse; there is no in-app chat to keep.
 */
class DikcizTranche096Test {

    private fun source(relative: String): String {
        val candidates = listOf(
            File("src/dikciz/$relative"),
            File("app/src/dikciz/$relative"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from ${File(".").absolutePath}")
        return file.readText()
    }

    private fun kotlin(name: String): String =
        source("kotlin/org/fossify/home/dikciz/$name")

    @Test
    fun assistantLibrarySurfaceIsGone() {
        assertFalse(
            File("src/dikciz/kotlin/org/fossify/home/dikciz/" +
                "DikcizAssistantLibrary.kt").exists() ||
                File("app/src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizAssistantLibrary.kt").exists(),
        )
        for (name in listOf(
            "DikcizCommandRegistry.kt",
            "DikcizNativeCommands.kt",
            "DikcizNativeData.kt",
            "DikcizOperationsActivity.kt",
            "DikcizOperationsTools.kt",
            "DikcizLauncherControlView.kt",
            "DikcizMcpResources.kt",
        )) {
            assertFalse(name, kotlin(name).contains("assistantLibrary"))
            assertFalse(name, kotlin(name).contains("AssistantLibrary"))
        }
        val control = kotlin("DikcizLauncherControlView.kt")
        assertFalse(control.contains("automation-debugger"))
        assertFalse(control.contains("assistant-library"))
        val strings = source("res/values/strings.xml")
        assertFalse(strings.contains("Skills, agents"))
        assertFalse(strings.contains("dikciz_launcher_control_library"))
        assertFalse(strings.contains("dikciz_launcher_control_debugger"))
    }

    @Test
    fun diagnosticsPickerOwnsEveryDiagnosticSection() {
        val home = kotlin("DikcizHomeActivity.kt") +
            kotlin("DikcizSettingsDialogs.kt") +
            kotlin("DiagnosticsScreens.kt")
        assertTrue(home.contains("showDiagnosticsPicker"))
        for (section in listOf(
            "overview", "debugger", "activity", "resources",
            "logging",
        )) {
            assertTrue(section, home.contains("\"$section\""))
        }
        assertTrue(home.contains("diagnostics:section:"))
        // The scattered Settings-root rows are gone: one
        // Diagnostics entry, no Activity & resources row and no
        // Logging section rows at the root.
        assertFalse(home.contains("settings:operations"))
        assertFalse(home.contains("dikciz_settings_operations"))
    }

    @Test
    fun operationsActivityIsDiagnosticsSectionsOnly() {
        val operations = kotlin("DikcizOperationsActivity.kt")
        assertTrue(operations.contains("R.string.dikciz_ops_title"))
        assertTrue(
            operations.contains(
                "setOf(\"history\", \"activity\", \"resources\")",
            ),
        )
        assertFalse(operations.contains("\"library\""))
        // MCP diagnostic tools stay: the history endpoint is
        // still wired through the tools class (simulate went
        // with the script runtime in 0.97.0).
        val tools = kotlin("DikcizOperationsTools.kt")
        assertTrue(tools.contains("DikcizAutomationDebugger.TYPE_HISTORY"))
        assertFalse(tools.contains("TYPE_SIMULATE"))
        assertFalse(tools.contains("renderLibrary"))
    }

    @Test
    fun backupsIgnoreRemovedAssistantSection() {
        // P3b moved the legacy-root exclusion into
        // DikcizBackupV3.isLegacyIgnoredPath; same invariant.
        assertTrue(
            DikcizBackupV3.isLegacyIgnoredPath("apps/x.json"),
        )
        assertTrue(
            DikcizBackupV3.isLegacyIgnoredPath(
                "assistant/x.json",
            ),
        )
        assertFalse(
            DikcizBackupV3.isLegacyIgnoredPath("pages/x.json"),
        )
        val backups = kotlin("DikcizBackups.kt")
        assertFalse(backups.contains("assistantFiles"))
    }
}
