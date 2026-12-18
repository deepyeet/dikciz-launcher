package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared read-time redactor for diagnostics surfaces (launcher log
 * tail, crash text, tsnet status, diagnostics bundle, in-settings
 * diagnostics page). Stored redaction is never trusted: log/crash
 * files live on shared storage and may have been written by an older
 * build or edited by hand, so every string that leaves through a
 * diagnostics endpoint passes through here first.
 *
 * Shapes scrubbed, in order:
 * - tsnet auth keys (`tskey-...`) and interactive-login auth URLs
 *   (any URL whose path/query carries an auth/login token, plus the
 *   `authURL` key by name at the object level);
 * - signed-URL query parameters (token/key/secret/password/auth/
 *   signature/expires-style credential parameters) while keeping the
 *   rest of the URL diagnosable;
 * - `Bearer ...` credentials and `key=value` / `key: value`
 *   assignments for credential-shaped keys;
 * - JWTs (`eyJ.... .... ....`);
 * - email addresses and phone-number-shaped runs in free text;
 * - absolute filesystem paths (reduced to basename; paths under the
 *   public Dikciz tree relativised to the part after `Dikciz/`);
 * - opaque long tokens in free text (crash/tsnet rule). Structured
 *   log field values are capped instead of blanked wholesale, so
 *   event IDs and hashes stay diagnosable; see [redactFieldValue].
 */
internal object DikcizRedaction {
    const val REDACTED = "[REDACTED]"

    private val SENSITIVE_KEY_FRAGMENTS = setOf(
        "api_key", "apikey", "authorization", "authurl", "auth_url",
        "cookie", "password", "passwd", "secret", "token", "authkey",
        "auth_key", "privatekey", "private_key",
    )

    private val TSKEY_PATTERN = Regex("""(?i)\btskey-[A-Za-z0-9][A-Za-z0-9-]*""")
    private val JWT_PATTERN = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""")
    private val BEARER_PATTERN = Regex("""(?i)\bbearer\s+[^\s,;]+""")
    private val ASSIGNMENT_PATTERN = Regex(
        """(?i)\b(api[_-]?key|authorization|cookie|password|passwd|secret|token|auth[_-]?key)\b(\s*[:=]\s*)[^\s,;]+""",
    )
    // Interactive-login / auth URLs are credential-equivalent while
    // enrolment is pending: never return one, in any field.
    private val AUTH_URL_PATTERN = Regex(
        """(?i)https?://[^\s"'<>]*(?:/auth\b|/login\b|auth[_-]?url|login[_-]?url|login\.tailscale\.com)[^\s"'<>]*""",
    )
    private val URL_PATTERN = Regex("""https?://[^\s"'<>]+""")
    private val SIGNED_PARAM_PATTERN = Regex(
        """(?i)([?&](?:token|key|secret|password|passwd|auth|signature|sig|access[_-]?key|api[_-]?key|x-amz-signature|x-amz-credential|x-goog-signature)=)[^&\s"'<>]*""",
    )
    private val EMAIL_PATTERN = Regex(
        """\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""",
    )
    // Phone-shaped: optional +, then digit groups separated by
    // space/dot/dash/parens, at least 9 digits total. Deliberately
    // requires separators or a leading + so bare IDs/epochs survive.
    private val PHONE_PATTERN = Regex(
        """(?<!\d)(?:\+\d[\d\s().-]{7,}\d|\(\d{3}\)\s*\d{3}[-.\s]\d{4}|\d{3}[-.\s]\d{3}[-.\s]\d{4})(?!\d)""",
    )
    private val ABSOLUTE_PATH_PATTERN = Regex(
        """(?<![\w.-])/(?:sdcard|storage|data|home|Users|var|etc|tmp|mnt|proc|sys)/[^\s"'<>:,;]*""",
    )
    // >=24 matches the crash-handler rule: a 24-char opaque token
    // is credential-shaped enough to blank in free text.
    private val OPAQUE_PATTERN = Regex("""[A-Za-z0-9+/=_-]{24,}""")
    private val CONTROL_PATTERN = Regex("""[\p{Cntrl}]""")

    fun isSensitiveKey(key: String): Boolean {
        val normalised = key.lowercase().replace("-", "_")
        return SENSITIVE_KEY_FRAGMENTS.any { fragment ->
            normalised.contains(fragment)
        }
    }

    /**
     * Free-text redaction (crash text, tsnet lastError/log lines,
     * watchdog errors). Opaque long tokens are blanked.
     */
    fun redactText(value: String, maximumCharacters: Int = Int.MAX_VALUE): String {
        var redacted = value
        redacted = AUTH_URL_PATTERN.replace(redacted, REDACTED)
        redacted = TSKEY_PATTERN.replace(redacted, REDACTED)
        redacted = JWT_PATTERN.replace(redacted, REDACTED)
        redacted = BEARER_PATTERN.replace(redacted, "Bearer $REDACTED")
        redacted = ASSIGNMENT_PATTERN.replace(redacted) { match ->
            match.groupValues[1] + match.groupValues[2] + REDACTED
        }
        redacted = URL_PATTERN.replace(redacted) { match ->
            SIGNED_PARAM_PATTERN.replace(match.value) { param ->
                param.groupValues[1] + REDACTED
            }
        }
        redacted = EMAIL_PATTERN.replace(redacted, REDACTED)
        redacted = PHONE_PATTERN.replace(redacted, REDACTED)
        redacted = ABSOLUTE_PATH_PATTERN.replace(redacted) { match ->
            relativisePath(match.value)
        }
        redacted = OPAQUE_PATTERN.replace(redacted, REDACTED)
        redacted = CONTROL_PATTERN.replace(redacted, " ")
        return if (redacted.length > maximumCharacters) {
            redacted.take(maximumCharacters)
        } else {
            redacted
        }
    }

    /**
     * Structured log-field redaction: credential shapes are scrubbed
     * exactly as in free text, but opaque values are capped rather
     * than blanked (event IDs/hashes are diagnostic). Absolute paths
     * are relativised/basename-reduced.
     */
    fun redactFieldString(value: String, maximumCharacters: Int = 256): String {
        var redacted = value
        redacted = AUTH_URL_PATTERN.replace(redacted, REDACTED)
        redacted = TSKEY_PATTERN.replace(redacted, REDACTED)
        redacted = JWT_PATTERN.replace(redacted, REDACTED)
        redacted = BEARER_PATTERN.replace(redacted, "Bearer $REDACTED")
        redacted = ASSIGNMENT_PATTERN.replace(redacted) { match ->
            match.groupValues[1] + match.groupValues[2] + REDACTED
        }
        redacted = URL_PATTERN.replace(redacted) { match ->
            SIGNED_PARAM_PATTERN.replace(match.value) { param ->
                param.groupValues[1] + REDACTED
            }
        }
        redacted = EMAIL_PATTERN.replace(redacted, REDACTED)
        redacted = PHONE_PATTERN.replace(redacted, REDACTED)
        redacted = ABSOLUTE_PATH_PATTERN.replace(redacted) { match ->
            relativisePath(match.value)
        }
        redacted = CONTROL_PATTERN.replace(redacted, " ")
        return redacted.take(maximumCharacters)
    }

    /**
     * Recursive projection of a structured value for diagnostics:
     * sensitive keys blanked, strings field-redacted and capped,
     * nesting/array/key-count bounded, anything unprojectable
     * replaced with "[omitted]" rather than serialised raw.
     */
    fun redactFieldValue(key: String, value: Any?, depth: Int = 0): Any {
        if (isSensitiveKey(key)) return REDACTED
        return when (value) {
            null, JSONObject.NULL -> JSONObject.NULL
            is String -> redactFieldString(value)
            is Number, is Boolean -> value
            is JSONObject -> {
                if (depth >= MAXIMUM_DEPTH) {
                    OMITTED
                } else {
                    val out = JSONObject()
                    var count = 0
                    for (nestedKey in value.keys().asSequence().sorted()) {
                        if (count >= MAXIMUM_KEYS) break
                        out.put(
                            nestedKey.take(MAXIMUM_KEY_CHARACTERS),
                            redactFieldValue(nestedKey, value.opt(nestedKey), depth + 1),
                        )
                        count += 1
                    }
                    out
                }
            }
            is JSONArray -> {
                if (depth >= MAXIMUM_DEPTH) {
                    OMITTED
                } else {
                    val out = JSONArray()
                    for (index in 0 until minOf(value.length(), MAXIMUM_ARRAY)) {
                        out.put(redactFieldValue("", value.opt(index), depth + 1))
                    }
                    out
                }
            }
            else -> OMITTED
        }
    }

    /** Project a log record's field map (keys sorted, capped). */
    fun redactFields(fields: JSONObject): JSONObject {
        val out = JSONObject()
        var count = 0
        for (key in fields.keys().asSequence().sorted()) {
            if (count >= MAXIMUM_KEYS) break
            out.put(key.take(MAXIMUM_KEY_CHARACTERS), redactFieldValue(key, fields.opt(key)))
            count += 1
        }
        return out
    }

    internal fun relativisePath(path: String): String {
        val treeIndex = maxOf(path.indexOf("/Frecency/"), path.indexOf("/Dikciz/"))
        if (treeIndex >= 0) {
            return path.substring(treeIndex + 1)
        }
        val trimmed = path.trimEnd('/')
        return trimmed.substringAfterLast('/').ifEmpty { REDACTED }
    }

    private const val OMITTED = "[omitted]"
    private const val MAXIMUM_DEPTH = 3
    private const val MAXIMUM_KEYS = 32
    private const val MAXIMUM_ARRAY = 16
    private const val MAXIMUM_KEY_CHARACTERS = 64
}
