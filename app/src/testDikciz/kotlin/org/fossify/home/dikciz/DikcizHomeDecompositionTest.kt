package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T3-2 (PLAN-REMAINDER v4): DikcizHomeActivity decomposition.
 * Settings dialogs live in DikcizSettingsDialogs.kt and UI /
 * automation command handlers in DikcizHomeCommandHandlers.kt as
 * internal extensions on the activity (mechanical move, no
 * behavior change). Pin the activity size ceiling and that the
 * extracted surfaces stay extracted.
 */
class DikcizHomeDecompositionTest {

    private fun source(name: String): String {
        val candidates = listOf(
            File("app/src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
            File("src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
            File("../app/src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("source not found: $name")
        return file.readText()
    }

    @Test
    fun homeActivityStaysUnderLineCeiling() {
        val activity = source("DikcizHomeActivity.kt")
        val lines = activity.count { it == '\n' } + 1
        assertTrue(
            "DikcizHomeActivity.kt is $lines lines, ceiling 16000",
            lines <= 16_000,
        )
    }

    @Test
    fun settingsDialogsAndCommandHandlersAreExtracted() {
        val activity = source("DikcizHomeActivity.kt")
        val dialogs = source("DikcizSettingsDialogs.kt")
        val handlers = source("DikcizHomeCommandHandlers.kt")
        assertTrue(
            dialogs.contains(
                "internal fun DikcizHomeActivity.showSettingsDialog(",
            ),
        )
        assertTrue(
            handlers.contains(
                "internal fun DikcizHomeActivity." +
                    "executeAutomationCommand(",
            ),
        )
        // No show*/automation-handler declarations remain as
        // activity members (calls are fine).
        val memberDecl = Regex(
            "(?m)^    (?:private|internal) fun " +
                "(show[A-Z]|\\w*Automation\\w*)\\(",
        )
        assertTrue(
            "extracted declarations remain in activity: " +
                memberDecl.findAll(activity)
                    .map { it.value.trim() }.toList(),
            !memberDecl.containsMatchIn(activity),
        )
    }
}
