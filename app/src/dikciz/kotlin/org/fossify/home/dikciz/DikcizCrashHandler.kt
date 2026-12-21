package org.fossify.home.dikciz

import android.os.Build
import java.io.File
import java.time.Instant
import org.fossify.home.BuildConfig

/**
 * Last-resort crash capture: writes the stack trace to
 * the log directory (crash-*.log) before delegating to the previous
 * handler (the process still dies; this only makes the next brief
 * MCP/file uptime enough to read why). If shared storage is
 * unavailable (permission trimmed/revoked), falls back to the
 * app-private logs directory so the trace is not lost with the
 * permission. Content is bounded to stack, thread, app version
 * and device/Android version — no configuration, arguments or
 * user data; exception messages are redacted (see [redactMessage])
 * because they can embed tokens, paths and request data.
 * Rotation keeps the newest [MAXIMUM_CRASH_FILES] files, each
 * capped at [MAXIMUM_CRASH_BYTES], and the stack text is built
 * bounded from the start rather than truncated after an unbounded
 * printStackTrace.
 */
internal object DikcizCrashHandler {
    const val MAXIMUM_CRASH_FILES = 10
    const val MAXIMUM_CRASH_BYTES = 64 * 1024
    private const val CRASH_FLUSH_TIMEOUT_MILLISECONDS = 2_000L
    private const val MAXIMUM_FRAMES = 200
    private const val MAXIMUM_CAUSES = 10
    private const val MAXIMUM_MESSAGE_CHARACTERS = 300
    private const val PREFIX = "crash-"
    private const val SUFFIX = ".log"

    @Volatile
    private var installed = false

    // One process death records one crash (review NB3): several
    // threads dying together must not arm the crash-loop guard
    // from a single incident.
    private val crashRecorded =
        java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var primaryDirectory: File? = null

    @Volatile
    private var fallbackDirectory: File? = null

    /**
     * Fail-safe install: never throws into the caller (a logger or
     * config store being constructed), and a failed install stays
     * uninstalled so a later call can retry. Repeat calls only
     * refresh the directories (the private fallback is typically
     * learned after the first, shared-storage-only install).
     */
    fun install(logDirectory: File, privateFallbackDirectory: File? = null) {
        runCatching {
            synchronized(this) {
                primaryDirectory = logDirectory
                if (privateFallbackDirectory != null) {
                    fallbackDirectory = privateFallbackDirectory
                }
                if (installed) return
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                    if (crashRecorded.compareAndSet(false, true)) {
                        DikcizCrashLoopGuard.recordProcessCrash()
                    }
                    runCatching {
                        val primary = primaryDirectory
                        // Flush queued log records (bounded) so the
                        // crash file and log tail agree about what
                        // happened last; never blocks on the writer
                        // thread itself.
                        primary?.let {
                            runCatching {
                                DikcizLogger.flushDirectory(
                                    it,
                                    CRASH_FLUSH_TIMEOUT_MILLISECONDS,
                                )
                            }
                        }
                        val written = primary?.let {
                            writeCrash(it, thread.name, throwable)
                        }
                        if (written == null) {
                            fallbackDirectory?.let {
                                writeCrash(it, thread.name, throwable)
                            }
                        }
                    }
                    if (previous != null) {
                        previous.uncaughtException(thread, throwable)
                    } else {
                        android.os.Process.killProcess(android.os.Process.myPid())
                    }
                }
                installed = true
            }
        }
    }

    internal fun writeCrash(
        logDirectory: File,
        threadName: String,
        throwable: Throwable,
        now: Instant = Instant.now(),
    ): File? {
        if (!logDirectory.isDirectory && !logDirectory.mkdirs()) return null
        val header = buildString {
            append("time=").append(now.toString()).append('\n')
            append("thread=").append(threadName.take(128)).append('\n')
            append("appVersion=").append(BuildConfig.VERSION_NAME).append('\n')
            append("device=").append(Build.MANUFACTURER).append(' ')
                .append(Build.MODEL).append('\n')
            append("android=").append(Build.VERSION.RELEASE)
                .append(" sdk=").append(Build.VERSION.SDK_INT).append('\n')
            append("messages=redacted").append('\n')
            append("---\n")
        }
        val stack = boundedStackTrace(
            throwable,
            (MAXIMUM_CRASH_BYTES - header.length).coerceAtLeast(0),
        )
        val content = (header + stack).toByteArray(Charsets.UTF_8)
        val bounded = if (content.size > MAXIMUM_CRASH_BYTES) {
            content.copyOf(MAXIMUM_CRASH_BYTES)
        } else {
            content
        }
        val file = File(
            logDirectory,
            PREFIX + now.toEpochMilli() + "-" +
                runCatching { android.os.Process.myPid() }.getOrDefault(0) + SUFFIX,
        )
        return runCatching {
            file.writeBytes(bounded)
            rotate(logDirectory)
            file
        }.getOrNull()
    }

    /**
     * Stack text built under a hard character budget: at most
     * [MAXIMUM_FRAMES] frames and [MAXIMUM_CAUSES] causes are ever
     * materialised, so a pathological cause chain cannot OOM the
     * dying process before the file is written. Messages pass
     * through [redactMessage]. Pure for tests.
     */
    internal fun boundedStackTrace(throwable: Throwable, maxCharacters: Int): String {
        if (maxCharacters <= 0) return ""
        val out = StringBuilder(minOf(maxCharacters, 8192))
        var current: Throwable? = throwable
        var causes = 0
        var framesLeft = MAXIMUM_FRAMES
        while (current != null && causes <= MAXIMUM_CAUSES) {
            if (causes > 0) appendBounded(out, "Caused by: ", maxCharacters)
            appendBounded(
                out,
                current::class.java.name + ": " + redactMessage(current.message) + "\n",
                maxCharacters,
            )
            val frames = current.stackTrace
            for (frame in frames) {
                if (framesLeft <= 0) break
                framesLeft -= 1
                appendBounded(out, "\tat $frame\n", maxCharacters)
                if (out.length >= maxCharacters) return out.toString()
            }
            if (frames.size > MAXIMUM_FRAMES) {
                appendBounded(out, "\t... frames truncated\n", maxCharacters)
            }
            if (current.suppressed.isNotEmpty()) {
                appendBounded(
                    out,
                    "\tsuppressed: " + current.suppressed.size + "\n",
                    maxCharacters,
                )
            }
            current = current.cause?.takeIf { it !== current }
            causes += 1
            if (out.length >= maxCharacters) return out.toString()
        }
        if (current != null) appendBounded(out, "... causes truncated\n", maxCharacters)
        return out.toString()
    }

    private fun appendBounded(out: StringBuilder, text: String, maxCharacters: Int) {
        val remaining = maxCharacters - out.length
        if (remaining <= 0) return
        out.append(if (text.length <= remaining) text else text.substring(0, remaining))
    }

    /**
     * Exception messages can embed bearer tokens, passwords, file
     * paths and request payloads; the crash file lives on shared
     * storage, so anything credential-shaped or long/opaque is
     * scrubbed and the remainder truncated. Pure for tests.
     */
    internal fun redactMessage(message: String?): String {
        if (message.isNullOrEmpty()) return ""
        var redacted = message
        redacted = BEARER_PATTERN.replace(redacted, "Bearer <redacted>")
        redacted = KEY_VALUE_PATTERN.replace(redacted) { match ->
            match.groupValues[1] + "=<redacted>"
        }
        redacted = OPAQUE_PATTERN.replace(redacted, "<redacted>")
        redacted = redacted.replace(CONTROL_PATTERN, " ")
        return redacted.take(MAXIMUM_MESSAGE_CHARACTERS)
    }

    private val BEARER_PATTERN = Regex("(?i)bearer\\s+\\S+")
    private val KEY_VALUE_PATTERN =
        Regex("(?i)(token|password|passwd|secret|authorization|api[_-]?key)\\s*[:=]\\s*\\S+")
    private val OPAQUE_PATTERN = Regex("[A-Za-z0-9+/=_-]{24,}")
    private val CONTROL_PATTERN = Regex("[\\p{Cntrl}]")

    private fun rotate(logDirectory: File) {
        val names = logDirectory.listFiles()
            ?.filter { it.name.startsWith(PREFIX) && it.name.endsWith(SUFFIX) }
            ?.map { it.name }
            .orEmpty()
        filesToDelete(names).forEach { name ->
            runCatching { File(logDirectory, name).delete() }
        }
    }

    /** Oldest-first names beyond the retention cap. Pure for tests. */
    internal fun filesToDelete(names: List<String>): List<String> {
        val sorted = names
            .filter { it.startsWith(PREFIX) && it.endsWith(SUFFIX) }
            .sorted()
        return if (sorted.size <= MAXIMUM_CRASH_FILES) {
            emptyList()
        } else {
            sorted.take(sorted.size - MAXIMUM_CRASH_FILES)
        }
    }
}
