package org.fossify.home.dikciz

/**
 * AG-W1 launch policy (E6 adjudication §3.12, §12):
 * which starts teach the app graph, and how much.
 * Pure Kotlin, exhaustive `when`, no `else`: a new
 * [DikcizLaunchSource] breaks compilation here until
 * its graph weight is ruled on.
 */

/** Who started the app: the owner, or automation. */
internal enum class LaunchOrigin { OWNER, AUTOMATION }

internal object DikcizGraphLaunchPolicy {

    /**
     * Graph weight for one start, or null to not record
     * and end the session. Automation (MCP, Tasker,
     * schedules, any non-owner actor) is never learned:
     * what an agent opens is not a habit of the owner,
     * and ending the session stops the graph linking
     * the app before it with the app after it.
     */
    fun weight(
        source: DikcizLaunchSource,
        origin: LaunchOrigin,
    ): Double? {
        if (origin == LaunchOrigin.AUTOMATION) return null
        return when (source) {
            // Predicted surfaces: feedback-loop guard.
            DikcizLaunchSource.Dock -> 0.5
            DikcizLaunchSource.Suggestion -> 0.5
            // Deliberate picks.
            DikcizLaunchSource.Search -> 1.0
            DikcizLaunchSource.Drawer -> 1.0
            DikcizLaunchSource.Home -> 1.0
            // The app summoned the owner / a deep link.
            DikcizLaunchSource.Notification -> 0.5
            DikcizLaunchSource.Shortcut -> 0.5
            DikcizLaunchSource.External -> 0.5
        }
    }
}
