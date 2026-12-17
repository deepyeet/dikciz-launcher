package org.fossify.home.dikciz

import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import org.fossify.home.BuildConfig

/**
 * Last-resort crash capture: writes the stack trace to
 * /sdcard/Dikciz/logs/crash-*.log before delegating to the previous
 * handler (the process still dies; this only makes the next brief
 * MCP/file uptime enough to read why). Content is bounded to stack,
 * thread, app version and device/Android version — no configuration,
 * arguments, tokens or user data. Rotation keeps the newest
 * [MAXIMUM_CRASH_FILES] files, each capped at [MAXIMUM_CRASH_BYTES].
 */
internal object DikcizCrashHandler {
    const val MAXIMUM_CRASH_FILES = 10
    const val MAXIMUM_CRASH_BYTES = 64 * 1024
    private const val PREFIX = "crash-"
    private const val SUFFIX = ".log"

    @Volatile
    private var installed = false

    fun install(logDirectory: File) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching { writeCrash(logDirectory, thread.name, throwable) }
                if (previous != null) {
                    previous.uncaughtException(thread, throwable)
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid())
                }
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
        val stack = StringWriter().also { writer ->
            PrintWriter(writer).use { throwable.printStackTrace(it) }
        }.toString()
        val header = buildString {
            append("time=").append(now.toString()).append('\n')
            append("thread=").append(threadName.take(128)).append('\n')
            append("appVersion=").append(BuildConfig.VERSION_NAME).append('\n')
            append("device=").append(Build.MANUFACTURER).append(' ')
                .append(Build.MODEL).append('\n')
            append("android=").append(Build.VERSION.RELEASE)
                .append(" sdk=").append(Build.VERSION.SDK_INT).append('\n')
            append("---\n")
        }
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
        file.writeBytes(bounded)
        rotate(logDirectory)
        return file
    }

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
