package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * PA4 find-and-act request model and exact matcher. Pure: no
 * Android imports. Matching is exact after normalization only --
 * no fuzzy, partial, case-folded or first-of-many behaviour, and
 * sensitive/hidden elements never reach this layer because
 * [DikcizCompactSnapshot.elements] already omits them.
 *
 * There is deliberately no semanticId in [FindQuery]: semantic
 * IDs exist only in the launcher, and find-act refuses the
 * launcher, so the field could never match (IF-05).
 */
internal data class FindQuery(
    val viewId: String?,
    val text: String?,
    val textHash: String?,
    val contentDescription: String?,
    val role: CompactRole?,
) {
    /** Field names only, for audit (never values). */
    val fieldNames: List<String>
        get() = listOfNotNull(
            "viewId".takeIf { viewId != null },
            "text".takeIf { text != null },
            "textHash".takeIf { textHash != null },
            "contentDescription".takeIf { contentDescription != null },
            "role".takeIf { role != null },
        )
}

internal enum class FindActionType(val wire: String) {
    TAP("tap"),
    LONG_PRESS("longPress"),
    SET_TEXT("setText"),
    SCROLL_FORWARD("scrollForward"),
    SCROLL_BACKWARD("scrollBackward");

    /** The single accessibilityAction this maps to. */
    val accessibilityAction: String
        get() = when (this) {
            TAP -> "click"
            LONG_PRESS -> "longClick"
            SET_TEXT -> "setText"
            SCROLL_FORWARD -> "scrollForward"
            SCROLL_BACKWARD -> "scrollBackward"
        }

    val requiredCapability: CompactAction
        get() = when (this) {
            TAP -> CompactAction.TAP
            LONG_PRESS -> CompactAction.LONG_PRESS
            SET_TEXT -> CompactAction.SET_TEXT
            SCROLL_FORWARD, SCROLL_BACKWARD -> CompactAction.SCROLL
        }

    companion object {
        fun fromWire(value: String): FindActionType? =
            entries.firstOrNull { it.wire == value }
    }
}

internal data class FindAction(
    val type: FindActionType,
    val text: String?,
)

internal data class FindActRequest(
    val packageName: String,
    val find: FindQuery,
    val action: FindAction,
    val expect: JSONObject,
    val expectFingerprint: String?,
    val timeoutMs: Int,
)

internal sealed interface FindResult {
    data class One(val element: CompactElement) : FindResult
    data object None : FindResult
    data class Several(
        val count: Int,
        val candidates: List<CompactElement>,
    ) : FindResult
}

internal object DikcizFindMatcher {
    const val MAX_CANDIDATES = 8

    /**
     * Exact match over every usable element (never the trimmed
     * compact list): all given values must equal after
     * normalization. viewId matches short and full form.
     * textHash is the hash of the full label, or of the full
     * description when there is no label.
     */
    fun match(
        all: List<CompactElement>,
        find: FindQuery,
        foregroundPackage: String?,
    ): FindResult {
        val text = find.text?.let(DikcizCompactSnapshot::normalize)
        val description = find.contentDescription
            ?.let(DikcizCompactSnapshot::normalize)
        val matches = all.filter { element ->
            (find.role == null || element.role == find.role) &&
                (find.viewId == null ||
                    viewIdMatches(element.viewId, find.viewId, foregroundPackage)) &&
                (text == null || element.label == text) &&
                (description == null ||
                    element.contentDescription == description) &&
                (find.textHash == null || textHashMatches(element, find.textHash))
        }
        return when {
            matches.isEmpty() -> FindResult.None
            matches.size == 1 -> FindResult.One(matches.single())
            else -> FindResult.Several(
                matches.size,
                matches.take(MAX_CANDIDATES),
            )
        }
    }

    private fun viewIdMatches(
        elementViewId: String?,
        query: String,
        foregroundPackage: String?,
    ): Boolean {
        if (elementViewId == null) return false
        if (elementViewId == query) return true
        // Short element id matches the full foreground form only;
        // stripping the prefix from an arbitrary query would let
        // "<fg>:id/com.other:id/send" match a foreign id (A4).
        // A short id never contains ':' or '/', so an element id
        // that does is a foreign full id: equality only.
        if (elementViewId.any { it == ':' || it == '/' }) return false
        val prefix = foregroundPackage?.let { "$it:id/" } ?: return false
        return query == prefix + elementViewId
    }

    private fun textHashMatches(
        element: CompactElement,
        query: String,
    ): Boolean {
        val full = element.label ?: element.contentDescription
            ?: return false
        return DikcizCompactSnapshot.textHash(full) == query
    }
}

/** Request parsing/validation shared by the tool and sequence step. */
internal object DikcizFindActRequest {
    const val TYPE = "findAct"
    const val MIN_TIMEOUT_MS = 500
    const val MAX_TIMEOUT_MS = 10_000
    const val DEFAULT_TIMEOUT_MS = 3_000
    const val MAX_SET_TEXT_CHARS = 8_192

    val REFUSED_PACKAGES = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "eu.psyb0t.dikciz.launcher",
        "eu.psyb0t.dikciz.launcher.debug",
    )

    private val TOP_KEYS = setOf(
        "packageName", "find", "action", "expect",
        "expectFingerprint", "timeoutMs",
    )
    private val FIND_KEYS = setOf(
        "viewId", "text", "textHash", "contentDescription", "role",
    )
    private val ACTION_KEYS = setOf("type", "text")

    private fun invalid(message: String): Nothing =
        throw DikcizAutomationRequestException("validation_failed", message)

    fun parse(
        request: JSONObject,
        launcherPackage: String?,
    ): FindActRequest {
        rejectUnknown(request, TOP_KEYS, "findAct")
        val packageName = request.opt("packageName") as? String
            ?: invalid("packageName is required")
        if (packageName.isEmpty() || packageName.length > 255 ||
            packageName.any { it.isWhitespace() || it.isISOControl() }
        ) {
            invalid("packageName is invalid")
        }
        if (packageName in REFUSED_PACKAGES ||
            packageName == launcherPackage
        ) {
            invalid(
                "findAct refuses the launcher and permission/" +
                    "installer packages",
            )
        }
        val find = parseFind(
            request.optJSONObject("find")
                ?: invalid("find object is required"),
        )
        val action = parseAction(
            request.optJSONObject("action")
                ?: invalid("action object is required"),
        )
        val expect = request.optJSONObject("expect")
            ?: invalid("expect object is required")
        validateExpect(expect)
        val expectFingerprint = when (val raw = request.opt("expectFingerprint")) {
            null -> null
            is String -> raw.takeIf {
                it.length == DikcizCompactSnapshot.FINGERPRINT_HEX_CHARS &&
                    it.all { char -> char in '0'..'9' || char in 'a'..'f' }
            } ?: invalid("expectFingerprint must be 32 lowercase hex")
            else -> invalid("expectFingerprint must be a string")
        }
        val timeoutMs = when (val raw = request.opt("timeoutMs")) {
            null -> DEFAULT_TIMEOUT_MS
            is Number -> {
                val value = raw.toDouble()
                if (value != kotlin.math.floor(value) ||
                    value.toInt() !in MIN_TIMEOUT_MS..MAX_TIMEOUT_MS
                ) {
                    invalid(
                        "timeoutMs must be $MIN_TIMEOUT_MS..$MAX_TIMEOUT_MS",
                    )
                }
                value.toInt()
            }
            else -> invalid("timeoutMs must be a number")
        }
        return FindActRequest(
            packageName, find, action, expect, expectFingerprint, timeoutMs,
        )
    }

    private fun parseFind(find: JSONObject): FindQuery {
        rejectUnknown(find, FIND_KEYS, "find")
        fun text(key: String, max: Int): String? {
            val raw = find.opt(key) ?: return null
            if (raw !is String || raw.length > max ||
                DikcizCompactSnapshot.normalize(raw).isEmpty()
            ) {
                invalid("find.$key must be a nonempty string")
            }
            return raw
        }
        val viewId = text("viewId", 512)
        val label = text("text", 4_096)
        val description = text("contentDescription", 4_096)
        val textHash = when (val raw = find.opt("textHash")) {
            null -> null
            is String -> raw.takeIf {
                it.length == DikcizCompactSnapshot.TEXT_HASH_HEX_CHARS &&
                    it.all { char -> char in '0'..'9' || char in 'a'..'f' }
            } ?: invalid("find.textHash must be 16 lowercase hex")
            else -> invalid("find.textHash must be a string")
        }
        val role = when (val raw = find.opt("role")) {
            null -> null
            is String -> CompactRole.entries.firstOrNull { it.wire == raw }
                ?: invalid("find.role is not a compact role")
            else -> invalid("find.role must be a string")
        }
        if (viewId == null && label == null && textHash == null &&
            description == null
        ) {
            invalid(
                "find needs at least one of viewId, text, " +
                    "textHash, contentDescription (role only narrows)",
            )
        }
        return FindQuery(viewId, label, textHash, description, role)
    }

    private fun parseAction(action: JSONObject): FindAction {
        rejectUnknown(action, ACTION_KEYS, "action")
        val type = (action.opt("type") as? String)
            ?.let(FindActionType::fromWire)
            ?: invalid(
                "action.type must be tap, longPress, setText, " +
                    "scrollForward or scrollBackward",
            )
        val text = action.opt("text")
        return if (type == FindActionType.SET_TEXT) {
            if (text !is String || text.length > MAX_SET_TEXT_CHARS) {
                invalid("action.text is required for setText")
            }
            FindAction(type, text)
        } else {
            if (text != null) {
                invalid("action.text is only valid for setText")
            }
            FindAction(type, null)
        }
    }

    /**
     * The expect object is exactly a verifiedAction
     * postcondition; reuse that validation verbatim rather than
     * forking the kind rules.
     */
    private fun validateExpect(expect: JSONObject) {
        DikcizVerifiedAction.validate(
            JSONObject()
                .put(
                    "action",
                    JSONObject().put("type", "tap")
                        .put("request", JSONObject()),
                )
                .put("postcondition", expect),
        )
    }

    private fun rejectUnknown(
        value: JSONObject,
        allowed: Set<String>,
        context: String,
    ) {
        val unknown = value.keys().asSequence()
            .filter { it !in allowed }
            .toList()
        if (unknown.isNotEmpty()) {
            invalid("$context has unknown fields: $unknown")
        }
    }

    /**
     * Synthetic inner accessibilityAction request used for the
     * pipeline checks (grant, policy, confirmation, rate). It is
     * byte-identical at PRECHECK and EXECUTE so a confirmation
     * approval binds across the retry; it carries the searched
     * label only so the owner confirmation can name it -- audit
     * projection excludes it, and it is never dispatched as a
     * command (no snapshotId/nodeId exists yet at check time).
     */
    fun syntheticInnerRequest(request: FindActRequest): JSONObject =
        JSONObject()
            .put("action", request.action.type.accessibilityAction)
            .put("packageName", request.packageName)
            .put("findLabel", searchedLabel(request.find))
            .put("binding", bindingHash(request))

    /**
     * A2: confirmation approvals bind to this hash, so an
     * approval for one entered text / selector / expectation
     * cannot be consumed by a different call that merely shares
     * the searched label. Only hashes enter: entered text and
     * expect values never appear verbatim in the synthetic
     * request, confirmation summary or audit projection (the
     * binding value is in no summary/projection allowlist; it
     * only feeds the policy HMAC digest).
     */
    fun bindingHash(request: FindActRequest): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        fun field(value: String?) {
            val bytes = (value ?: "\u0000").toByteArray(Charsets.UTF_8)
            digest.update(bytes.size.toString().toByteArray(Charsets.UTF_8))
            digest.update(':'.code.toByte())
            digest.update(bytes)
            digest.update(';'.code.toByte())
        }
        field("findActBinding1")
        field(request.packageName)
        field(request.action.type.wire)
        field(request.find.viewId)
        field(request.find.text)
        field(request.find.textHash)
        field(request.find.contentDescription)
        field(request.find.role?.wire)
        field(
            request.action.text?.let {
                DikcizCanonicalJson.sha256Hex(it.toByteArray(Charsets.UTF_8))
            },
        )
        field(request.expectFingerprint)
        field(
            DikcizCanonicalJson.sha256Hex(
                DikcizCanonicalJson.canonicalize(request.expect)
                    .toByteArray(Charsets.UTF_8),
            ),
        )
        field(request.timeoutMs.toString())
        return DikcizCanonicalJson.hex(digest.digest())
    }

    /** What the owner confirmation names as searched-for. */
    fun searchedLabel(find: FindQuery): String =
        find.text ?: find.contentDescription ?: find.viewId
            ?: find.textHash ?: ""

    /**
     * A3: owner-confirmation rendering of a searched label.
     * Long or control-bearing labels are sanitized and cut with
     * a marker instead of omitted, so the owner never approves
     * an unnamed target. Null only when nothing printable
     * remains. The binding digest still covers the full label.
     */
    fun confirmationLabel(raw: String): String? {
        val cleaned = raw.filterNot(Char::isISOControl).trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.length <= 80) return cleaned
        var end = 77
        if (Character.isHighSurrogate(cleaned[end - 1])) end -= 1
        return cleaned.substring(0, end) + "..."
    }
}
