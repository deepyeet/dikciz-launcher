package org.fossify.home.dikciz

/**
 * Captive-portal connectivity-check profile behind the
 * Connectivity dock tile. Android's NetworkMonitor probes the
 * `captive_portal_*` Settings.Global endpoints to validate a
 * network; the stock endpoints (google.com/gstatic) fail
 * validation in mainland China, and a google.cn override
 * breaks validation elsewhere, so the tile flips between two
 * profiles:
 *
 * - [Profile.China]: explicit google.cn https/http probes plus
 *   the MIUI/Huawei hicloud fallback over http (the fallback
 *   is a redirect-detection probe, so http is deliberate),
 *   mode/use_https pinned to 1, every other key deleted.
 * - [Profile.RestOfWorld]: delete-to-stock — every
 *   `captive_portal_*` key absent (mode/use_https absent or 1
 *   also classifies rest-of-world, since 1 is the stock
 *   value), so Android's built-in endpoints apply.
 *
 * Anything else is [Profile.Custom] (including a partial
 * write and the old explicit-google.com profile); a failed
 * read is [Profile.Unknown]. Classification is pure over the
 * raw Settings.Global strings so it is unit-testable without
 * Android, and the write sequence runs through an injected
 * shell-runner seam for the same reason. Commands are fixed
 * quoted strings only — no value from the device or the user
 * is ever interpolated into a shell command.
 *
 * A flip only takes effect when a network reconnects:
 * NetworkMonitor snapshots the probe config per network, so
 * the success outcome carries the reconnect caveat instead of
 * claiming the current network revalidated.
 */
internal object DikcizConnectivityCheck {
    enum class Profile { China, RestOfWorld, Custom, Unknown }

    data class Classification(
        val profile: Profile,
        /**
         * For [Profile.Custom], the keys that keep the nearer
         * profile (fewest mismatches, rest-of-world on a tie)
         * from matching, in [KEYS] order. Empty otherwise.
         */
        val mismatchedKeys: List<String> = emptyList(),
    )

    const val KEY_HTTPS_URL = "captive_portal_https_url"
    const val KEY_HTTP_URL = "captive_portal_http_url"
    const val KEY_FALLBACK_URL = "captive_portal_fallback_url"
    const val KEY_SERVER = "captive_portal_server"
    const val KEY_OTHER_HTTPS_URLS =
        "captive_portal_other_https_urls"
    const val KEY_OTHER_HTTP_URLS =
        "captive_portal_other_http_urls"
    const val KEY_OTHER_FALLBACK_URLS =
        "captive_portal_other_fallback_urls"
    const val KEY_FALLBACK_PROBE_SPECS =
        "captive_portal_fallback_probe_specs"
    const val KEY_MODE = "captive_portal_mode"
    const val KEY_USE_HTTPS = "captive_portal_use_https"

    /** Every key read for classification, in report order. */
    val KEYS: List<String> = listOf(
        KEY_HTTPS_URL,
        KEY_HTTP_URL,
        KEY_FALLBACK_URL,
        KEY_SERVER,
        KEY_OTHER_HTTPS_URLS,
        KEY_OTHER_HTTP_URLS,
        KEY_OTHER_FALLBACK_URLS,
        KEY_FALLBACK_PROBE_SPECS,
        KEY_MODE,
        KEY_USE_HTTPS,
    )

    const val CHINA_HTTPS_URL =
        "https://www.google.cn/generate_204"
    const val CHINA_HTTP_URL =
        "http://www.google.cn/generate_204"
    const val CHINA_FALLBACK_URL =
        "http://connectivitycheck.platform.hicloud.com" +
            "/generate_204"

    /** Short per-command timeout; `settings` is local and fast. */
    const val COMMAND_TIMEOUT_MILLISECONDS = 5_000L

    /** Total budget for one flip's whole command sequence. */
    const val TOTAL_BUDGET_MILLISECONDS = 30_000L

    /** Output cap: `settings put/delete` prints nothing useful. */
    const val MAXIMUM_OUTPUT_BYTES = 4_096

    private val DELETED_ON_EVERY_WRITE: List<String> = listOf(
        KEY_SERVER,
        KEY_OTHER_HTTPS_URLS,
        KEY_OTHER_HTTP_URLS,
        KEY_OTHER_FALLBACK_URLS,
        KEY_FALLBACK_PROBE_SPECS,
    )

    /**
     * Classify raw Settings.Global values (null value = key
     * absent; null map = the read itself failed). Values are
     * compared exactly: a non-numeric mode, an empty string,
     * or an explicit stock URL is Custom, never guessed at.
     */
    fun classify(raw: Map<String, String?>?): Classification {
        if (raw == null) return Classification(Profile.Unknown)
        val chinaMismatches = KEYS.filter { key ->
            !matchesChina(key, raw[key])
        }
        if (chinaMismatches.isEmpty()) {
            return Classification(Profile.China)
        }
        val rowMismatches = KEYS.filter { key ->
            !matchesRestOfWorld(key, raw[key])
        }
        if (rowMismatches.isEmpty()) {
            return Classification(Profile.RestOfWorld)
        }
        val mismatched = if (
            rowMismatches.size <= chinaMismatches.size
        ) {
            rowMismatches
        } else {
            chinaMismatches
        }
        return Classification(Profile.Custom, mismatched)
    }

    private fun matchesChina(key: String, value: String?): Boolean =
        when (key) {
            KEY_HTTPS_URL -> value == CHINA_HTTPS_URL
            KEY_HTTP_URL -> value == CHINA_HTTP_URL
            KEY_FALLBACK_URL -> value == CHINA_FALLBACK_URL
            KEY_MODE, KEY_USE_HTTPS -> value == "1"
            else -> value == null
        }

    private fun matchesRestOfWorld(
        key: String,
        value: String?,
    ): Boolean = when (key) {
        // 1 is the stock value for both, so an explicit 1 is
        // still rest-of-world; anything else (0, non-numeric)
        // is a real override.
        KEY_MODE, KEY_USE_HTTPS -> value == null || value == "1"
        else -> value == null
    }

    /**
     * Where a tap goes: China flips to rest-of-world,
     * rest-of-world flips to China, and Custom/Unknown reset
     * to rest-of-world (the safe default outside China).
     */
    fun flipTarget(current: Profile): Profile = when (current) {
        Profile.China -> Profile.RestOfWorld
        Profile.RestOfWorld -> Profile.China
        Profile.Custom, Profile.Unknown -> Profile.RestOfWorld
    }

    /**
     * Fixed shell commands that write [target] (China or
     * RestOfWorld only). https_url goes first so a partial
     * write already points the primary probe at the target
     * profile's endpoint (or back to stock); the auxiliary
     * auxiliary/probe_specs/server keys are deleted on every
     * write so a leftover override cannot keep the result
     * Custom.
     */
    fun commandsFor(target: Profile): List<String> = when (target) {
        Profile.China -> listOf(
            put(KEY_HTTPS_URL, CHINA_HTTPS_URL),
            put(KEY_HTTP_URL, CHINA_HTTP_URL),
            put(KEY_FALLBACK_URL, CHINA_FALLBACK_URL),
            put(KEY_MODE, "1"),
            put(KEY_USE_HTTPS, "1"),
        ) + DELETED_ON_EVERY_WRITE.map(::delete)
        Profile.RestOfWorld -> listOf(
            delete(KEY_HTTPS_URL),
            delete(KEY_HTTP_URL),
            delete(KEY_FALLBACK_URL),
        ) + DELETED_ON_EVERY_WRITE.map(::delete) + listOf(
            delete(KEY_MODE),
            delete(KEY_USE_HTTPS),
        )
        Profile.Custom, Profile.Unknown -> emptyList()
    }

    private fun put(key: String, value: String): String =
        "settings put global $key '$value'"

    private fun delete(key: String): String =
        "settings delete global $key"

    /** Runs one fixed command; returns its exit code. */
    fun interface ShellRunner {
        fun run(command: String, timeoutMilliseconds: Long): Int
    }

    sealed interface WriteOutcome {
        val target: Profile
        val readBack: Classification
        val message: String
    }

    data class WriteSuccess(
        override val target: Profile,
        override val readBack: Classification,
    ) : WriteOutcome {
        override val message: String
            get() = "Connectivity check: ${profileName(target)} " +
                "profile set; applies on next network " +
                "reconnect — toggle Wi-Fi/airplane to apply now"
    }

    data class WriteFailure(
        override val target: Profile,
        override val readBack: Classification,
        /** The command (or budget stage) that stopped the flip. */
        val stage: String,
        val exitCode: Int? = null,
        val cause: Throwable? = null,
    ) : WriteOutcome {
        override val message: String
            get() {
                val reason = when {
                    exitCode != null -> "exit $exitCode"
                    cause != null ->
                        cause.message
                            ?: cause.javaClass.simpleName
                    else -> "total time budget exceeded"
                }
                return "Connectivity check flip to " +
                    "${profileName(target)} stopped at " +
                    "$stage ($reason); current profile: " +
                    profileName(readBack.profile)
            }
    }

    data class WriteUnverified(
        override val target: Profile,
        override val readBack: Classification,
    ) : WriteOutcome {
        override val message: String
            get() = "Connectivity check writes for " +
                "${profileName(target)} reported success but " +
                "read-back is ${profileName(readBack.profile)}" +
                if (readBack.mismatchedKeys.isEmpty()) {
                    ""
                } else {
                    " (mismatched: " +
                        readBack.mismatchedKeys.joinToString() +
                        ")"
                }
    }

    fun profileName(profile: Profile): String = when (profile) {
        Profile.China -> "China"
        Profile.RestOfWorld -> "rest-of-world"
        Profile.Custom -> "custom"
        Profile.Unknown -> "unknown"
    }

    /**
     * Run [target]'s command sequence through [runner],
     * stopping at the first failure (non-zero exit, thrown
     * error, or total-budget exhaustion), then verify by
     * [readBack] classification. Success is claimed only
     * when the read-back actually is [target]; a partial
     * write surfaces as its honest Custom read-back.
     */
    // detekt: bridge boundary - any shell-runner failure converts to a WriteFailure naming the command stage, cause retained on the outcome
    @Suppress("TooGenericExceptionCaught")
    fun writeProfile(
        target: Profile,
        runner: ShellRunner,
        readBack: () -> Classification,
        budgetMilliseconds: Long = TOTAL_BUDGET_MILLISECONDS,
        clock: () -> Long = System::currentTimeMillis,
    ): WriteOutcome {
        val startedAt = clock()
        for (command in commandsFor(target)) {
            val remaining = budgetMilliseconds -
                (clock() - startedAt)
            if (remaining <= 0) {
                return WriteFailure(
                    target = target,
                    readBack = readBack(),
                    stage = "before '$command'",
                )
            }
            val exitCode = try {
                runner.run(
                    command,
                    minOf(COMMAND_TIMEOUT_MILLISECONDS, remaining),
                )
            } catch (exception: Exception) {
                return WriteFailure(
                    target = target,
                    readBack = readBack(),
                    stage = "'$command'",
                    cause = exception,
                )
            }
            if (exitCode != 0) {
                return WriteFailure(
                    target = target,
                    readBack = readBack(),
                    stage = "'$command'",
                    exitCode = exitCode,
                )
            }
        }
        val verified = readBack()
        return if (verified.profile == target) {
            WriteSuccess(target, verified)
        } else {
            WriteUnverified(target, verified)
        }
    }

    /**
     * Full read-back for the long-press detail dialog: the
     * classification plus every raw value, absent keys named
     * as absent rather than omitted.
     */
    fun detailText(
        raw: Map<String, String?>?,
        classification: Classification,
    ): String {
        val header = when (classification.profile) {
            Profile.China ->
                "China profile (google.cn probes). " +
                    "Tap flips to rest-of-world."
            Profile.RestOfWorld ->
                "Rest-of-world profile (stock endpoints). " +
                    "Tap flips to China."
            Profile.Custom ->
                "Custom profile; mismatched keys: " +
                    classification.mismatchedKeys.joinToString() +
                    ". Tap resets to rest-of-world."
            Profile.Unknown ->
                "Profile unknown: reading Settings.Global " +
                    "failed. Tap resets to rest-of-world."
        }
        if (raw == null) return header
        val values = KEYS.joinToString("\n") { key ->
            "$key = ${raw[key] ?: "(absent)"}"
        }
        return "$header\n\n$values"
    }
}
