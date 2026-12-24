package org.fossify.home.dikciz

/**
 * Shareable crash report (P3a-T4). Built only from structured
 * fields: app version, flavor, Android version, date,
 * exception type, and per frame class/method/line. Never the
 * exception message, device name, log lines, paths, or times
 * beyond the date. Nothing is sent; the owner saves or shares
 * it through Android dialogs after seeing it in full.
 */
internal object CrashReport {
    fun build(
        appVersion: String,
        flavor: String,
        androidVersion: String,
        date: String,
        throwable: Throwable?,
    ): String {
        val out = StringBuilder()
        header(out, appVersion, flavor, androidVersion, date)
        if (throwable == null) {
            out.append("No crash recorded.\n")
            return out.toString()
        }
        var current: Throwable? = throwable
        var causes = 0
        while (current != null && causes <= MAXIMUM_CAUSES) {
            if (causes > 0) out.append("Caused by: ")
            out.append(current::class.java.name).append('\n')
            current.stackTrace.take(MAXIMUM_FRAMES).forEach { frame ->
                out.append("  at ")
                    .append(frame.className)
                    .append('.')
                    .append(frame.methodName)
                    .append(':')
                    .append(frame.lineNumber)
                    .append('\n')
            }
            current = current.cause?.takeIf { it !== current }
            causes += 1
        }
        return out.toString()
    }

    /**
     * Same report from a crash file's text. Only the header
     * fields named above and type/frame structure are read;
     * message text after the type is dropped.
     */
    fun fromCrashFile(
        text: String,
        flavor: String,
    ): String {
        var appVersion = ""
        var androidVersion = ""
        var date = ""
        val body = StringBuilder()
        var inBody = false
        text.lineSequence().forEach { line ->
            when {
                !inBody && line == "---" -> inBody = true
                !inBody && line.startsWith("appVersion=") ->
                    appVersion = line.removePrefix("appVersion=")
                !inBody && line.startsWith("android=") ->
                    androidVersion = line.removePrefix("android=")
                        .substringBefore(" sdk=")
                !inBody && line.startsWith("time=") ->
                    date = line.removePrefix("time=")
                        .substringBefore('T')
                inBody -> appendBodyLine(body, line)
                else -> Unit
            }
        }
        val out = StringBuilder()
        header(out, appVersion, flavor, androidVersion, date)
        if (body.isEmpty()) {
            out.append("No crash recorded.\n")
        } else {
            out.append(body)
        }
        return out.toString()
    }

    private fun appendBodyLine(body: StringBuilder, line: String) {
        val trimmed = line.trim()
        when {
            trimmed.startsWith("at ") -> {
                val frame = FRAME_PATTERN.matchEntire(
                    trimmed.removePrefix("at "),
                ) ?: return
                body.append("  at ")
                    .append(frame.groupValues[1])
                    .append(':')
                    .append(frame.groupValues[2])
                    .append('\n')
            }
            trimmed.startsWith("Caused by: ") -> {
                val type = trimmed.removePrefix("Caused by: ")
                    .substringBefore(':')
                    .trim()
                if (TYPE_PATTERN.matches(type)) {
                    body.append("Caused by: ").append(type)
                        .append('\n')
                }
            }
            else -> {
                val type = trimmed.substringBefore(':').trim()
                if (TYPE_PATTERN.matches(type)) {
                    body.append(type).append('\n')
                }
            }
        }
    }

    private fun header(
        out: StringBuilder,
        appVersion: String,
        flavor: String,
        androidVersion: String,
        date: String,
    ) {
        out.append("Frecency crash report\n")
        out.append("App version: ").append(appVersion).append('\n')
        out.append("Flavor: ").append(flavor).append('\n')
        out.append("Android version: ")
            .append(androidVersion).append('\n')
        out.append("Date: ").append(date).append('\n')
    }

    private const val MAXIMUM_FRAMES = 200
    private const val MAXIMUM_CAUSES = 10
    private val TYPE_PATTERN =
        Regex("[A-Za-z_$][A-Za-z0-9_$.]*")
    private val FRAME_PATTERN =
        Regex("([A-Za-z_$][A-Za-z0-9_$.]*)\\([^)]*:(-?\\d+)\\)")
}
