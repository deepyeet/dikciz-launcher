package org.fossify.home.dikciz

import java.security.MessageDigest
import java.text.Normalizer
import org.json.JSONArray
import org.json.JSONObject

/**
 * Compact snapshot (PA3): a capped, field-content-free rendering of
 * an already-finished, already-redacted snapshot for the same
 * caller. Pure: no Android imports, so every rule is unit-tested
 * over invented trees. The full snapshot stays the source of
 * truth; compact can never show anything the full result for the
 * same caller would not (CS-1; spec-required hint/window are the
 * recorded exception), and field text is never written, hashed
 * or measured (CS-3) -- a field shows hint, hasText and its
 * accessibility contentDescription, never its text.
 *
 * [SnapshotNode.text] for an editable node is read exactly once,
 * to derive `hasText`; it never reaches the rendered answer, the
 * fingerprint, or a label (fields never get labels and are
 * excluded from ancestor labels).
 */
@Suppress("LongParameterList")
internal data class SnapshotNode(
    val index: Int,
    val parent: Int?,
    val semanticId: String?,
    val viewId: String?,
    val className: String?,
    val text: String?,
    val contentDescription: String?,
    val hint: String?,
    val showingHint: Boolean,
    val clickable: Boolean,
    val longClickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val enabled: Boolean,
    val checked: Boolean,
    val selected: Boolean,
    val focused: Boolean,
    val sensitive: Boolean,
    val visible: Boolean,
)

internal enum class CompactRole {
    BUTTON, FIELD, SWITCH, CHECKBOX, RADIO, TAB, LIST, IMAGE, ITEM;

    val wire: String get() = name.lowercase()
}

internal enum class CompactAction {
    TAP, LONG_PRESS, SET_TEXT, SCROLL;

    val wire: String
        get() = when (this) {
            TAP -> "tap"
            LONG_PRESS -> "longPress"
            SET_TEXT -> "setText"
            SCROLL -> "scroll"
        }
}

internal enum class CompactState {
    DISABLED, CHECKED, UNCHECKED, SELECTED, FOCUSED;

    val wire: String get() = name.lowercase()
}

internal data class CompactElement(
    val nodeIndex: Int,
    val role: CompactRole,
    val semanticId: String?,
    val viewId: String?,
    val label: String?,
    val contentDescription: String?,
    val hint: String?,
    val can: Set<CompactAction>,
    val state: Set<CompactState>,
    val hasText: Boolean?,
)

internal object DikcizCompactSnapshot {
    const val MAX_ELEMENTS = 120
    const val MAX_BYTES = 8_192
    const val MAX_TEXT_CHARS = 80
    const val MAX_VIEW_ID_CHARS = 120
    const val MAX_LABEL_PIECES = 3
    const val FINGERPRINT_HEX_CHARS = 32
    const val TEXT_HASH_HEX_CHARS = 16
    private const val FINGERPRINT_VERSION = "cfp2"
    const val MAX_WINDOW_CHARS = 80
    const val MAX_APP_CHARS = 255
    /** Accessibility compact source caps (captureSnapshot). */
    const val COMPACT_SOURCE_MAX_NODES = 256
    const val COMPACT_SOURCE_MAX_DEPTH = 16
    private const val LABEL_SEPARATOR = " · "

    /** NFC, trim, whitespace runs (incl. NBSP) to one space. */
    fun normalize(value: String): String {
        val nfc = Normalizer.normalize(value, Normalizer.Form.NFC)
        val out = StringBuilder(nfc.length)
        var pendingSpace = false
        for (char in nfc) {
            if (char.isWhitespace() || char == '\u00A0') {
                pendingSpace = out.isNotEmpty()
            } else {
                if (pendingSpace) out.append(' ')
                pendingSpace = false
                out.append(char)
            }
        }
        return out.toString()
    }

    private fun normalizedOrNull(value: String?): String? =
        value?.let(::normalize)?.ifEmpty { null }

    private fun isUsable(node: SnapshotNode): Boolean =
        node.visible && !node.sensitive && (
            node.clickable || node.longClickable || node.editable ||
                node.scrollable || node.checkable ||
                !node.semanticId.isNullOrEmpty()
            )

    private fun roleOf(node: SnapshotNode): CompactRole {
        val simple = node.className?.substringAfterLast('.').orEmpty()
        return when {
            node.editable || simple.endsWith("EditText") ->
                CompactRole.FIELD
            simple.endsWith("Switch") -> CompactRole.SWITCH
            simple.endsWith("CheckBox") -> CompactRole.CHECKBOX
            simple.endsWith("RadioButton") -> CompactRole.RADIO
            simple.endsWith("Tab") || simple.contains("TabLayout") ->
                CompactRole.TAB
            node.scrollable -> CompactRole.LIST
            simple.endsWith("Button") -> CompactRole.BUTTON
            simple.endsWith("ImageView") -> CompactRole.IMAGE
            else -> CompactRole.ITEM
        }
    }

    /**
     * Every usable element, uncut, in node order. PA4 matching
     * runs on this list, never on the trimmed rendering.
     * [foregroundPackage] only shortens view IDs.
     */
    fun elements(
        nodes: List<SnapshotNode>,
        foregroundPackage: String? = null,
    ): List<CompactElement> {
        val children = HashMap<Int, MutableList<SnapshotNode>>()
        for (node in nodes) {
            node.parent?.let { parent ->
                children.getOrPut(parent) { mutableListOf() }.add(node)
            }
        }
        return nodes.filter(::isUsable).map { node ->
            elementOf(node, children, foregroundPackage)
        }
    }

    private fun elementOf(
        node: SnapshotNode,
        children: Map<Int, List<SnapshotNode>>,
        foregroundPackage: String?,
    ): CompactElement {
        val role = roleOf(node)
        val description = normalizedOrNull(node.contentDescription)
        val hint = if (role == CompactRole.FIELD) {
            normalizedOrNull(node.hint)
        } else {
            null
        }
        val label = if (role == CompactRole.FIELD) {
            null
        } else {
            normalizedOrNull(node.text) ?: if (description == null) {
                descendantLabel(node, children)
            } else {
                null
            }
        }
        val can = linkedSetOf<CompactAction>()
        if (node.clickable) can += CompactAction.TAP
        if (node.longClickable) can += CompactAction.LONG_PRESS
        if (role == CompactRole.FIELD && node.editable) {
            can += CompactAction.SET_TEXT
        }
        if (node.scrollable) can += CompactAction.SCROLL
        val state = linkedSetOf<CompactState>()
        if (!node.enabled) state += CompactState.DISABLED
        if (node.checkable) {
            state += if (node.checked) {
                CompactState.CHECKED
            } else {
                CompactState.UNCHECKED
            }
        }
        if (node.selected) state += CompactState.SELECTED
        if (node.focused) state += CompactState.FOCUSED
        return CompactElement(
            nodeIndex = node.index,
            role = role,
            semanticId = node.semanticId?.ifEmpty { null },
            viewId = shortViewId(node.viewId, foregroundPackage),
            label = label,
            contentDescription = description,
            hint = hint,
            can = can,
            state = state,
            hasText = if (role == CompactRole.FIELD) {
                hasText(node)
            } else {
                null
            },
        )
    }

    /**
     * Field content presence only: text exists, is not blank, is
     * not the hint, and the node is not merely showing its hint.
     * The content itself is never retained past this check.
     */
    private fun hasText(node: SnapshotNode): Boolean {
        if (node.showingHint) return false
        val text = normalizedOrNull(node.text) ?: return false
        return text != normalizedOrNull(node.hint)
    }

    /**
     * Up to [MAX_LABEL_PIECES] descendant texts in node order,
     * joined with " · ". A descendant that is usable itself (or a
     * field, or sensitive) contributes nothing and prunes its
     * whole subtree, so a button inside a row never leaks its
     * label into the row and field content never appears.
     */
    private fun descendantLabel(
        node: SnapshotNode,
        children: Map<Int, List<SnapshotNode>>,
    ): String? {
        val pieces = mutableListOf<String>()
        val visited = mutableSetOf(node.index)
        val stack = ArrayDeque<SnapshotNode>()
        children[node.index].orEmpty()
            .asReversed().forEach(stack::addLast)
        while (stack.isNotEmpty() && pieces.size < MAX_LABEL_PIECES) {
            val current = stack.removeLast()
            if (!visited.add(current.index)) continue
            if (!current.visible || current.sensitive ||
                isUsable(current) || roleOf(current) == CompactRole.FIELD
            ) {
                continue
            }
            val piece = normalizedOrNull(current.text)
                ?: normalizedOrNull(current.contentDescription)
            if (piece != null) pieces += piece
            children[current.index].orEmpty()
                .asReversed().forEach(stack::addLast)
        }
        return pieces.ifEmpty { null }?.joinToString(LABEL_SEPARATOR)
    }

    private fun shortViewId(
        viewId: String?,
        foregroundPackage: String?,
    ): String? {
        val raw = viewId?.ifEmpty { null } ?: return null
        val prefix = foregroundPackage?.let { "$it:id/" }
        val short = if (prefix != null && raw.startsWith(prefix)) {
            raw.removePrefix(prefix)
        } else {
            raw
        }
        return short.takeIf { it.length <= MAX_VIEW_ID_CHARS }
    }

    fun sensitiveOmitted(nodes: List<SnapshotNode>): Boolean =
        nodes.any { it.visible && it.sensitive }

    /** Window title as rendered/fingerprinted: bounded (B2). */
    fun boundedWindow(window: String?): String? {
        val raw = window?.ifEmpty { null } ?: return null
        if (raw.length <= MAX_WINDOW_CHARS) return raw
        var end = MAX_WINDOW_CHARS
        if (Character.isHighSurrogate(raw[end - 1])) end -= 1
        return raw.substring(0, end)
    }

    /** App/package as rendered/fingerprinted: bounded (B2). */
    fun boundedApp(app: String?): String? =
        app?.ifEmpty { null }?.take(MAX_APP_CHARS)

    /**
     * Change hint only, never a lock: first 32 hex of SHA-256
     * over length-prefixed values -- version tag, bounded app,
     * bounded window, sourceComplete, then the sorted multiset
     * of per-element tuples (role, semanticId, viewId, full
     * label, description, hint, can, state without focused,
     * hasText), last sensitiveOmitted. Order-insensitive (B1):
     * BFS compact capture and DFS find-act walk of the same
     * screen hash identically; a pure reorder of identical
     * elements is "unchanged", consistent with position being
     * excluded. Null and empty app/window differ. Time, element
     * id, focus and field content are excluded (only hasText).
     */
    fun fingerprint(
        app: String?,
        window: String?,
        all: List<CompactElement>,
        sensitiveOmitted: Boolean,
        sourceComplete: Boolean = true,
    ): String {
        fun tuple(fields: List<String?>): String {
            val out = StringBuilder()
            for (value in fields) {
                if (value == null) {
                    out.append("-1:;")
                } else {
                    val bytes = value.toByteArray(Charsets.UTF_8)
                    out.append(bytes.size).append(':').append(value)
                        .append(';')
                }
            }
            return out.toString()
        }
        val tuples = all.map { element ->
            tuple(
                listOf(
                    element.role.wire,
                    element.semanticId,
                    element.viewId,
                    element.label,
                    element.contentDescription,
                    element.hint,
                    element.can.map { it.wire }.sorted()
                        .joinToString(","),
                    element.state
                        .filter { it != CompactState.FOCUSED }
                        .map { it.wire }.sorted().joinToString(","),
                    element.hasText?.toString(),
                ),
            )
        }.sorted()
        val digest = MessageDigest.getInstance("SHA-256")
        fun field(value: String?) {
            digest.update(tuple(listOf(value)).toByteArray(Charsets.UTF_8))
        }
        field(FINGERPRINT_VERSION)
        // Null vs empty stays distinct for direct callers;
        // render/service normalize empty to null on both sides.
        field(app?.let { boundedApp(it) ?: "" })
        field(window?.let { boundedWindow(it) ?: "" })
        field(sourceComplete.toString())
        field(all.size.toString())
        tuples.forEach { digest.update(it.toByteArray(Charsets.UTF_8)) }
        field(sensitiveOmitted.toString())
        return hex(digest.digest()).take(FINGERPRINT_HEX_CHARS)
    }

    /**
     * B1: the accessibility compact source subset of a complete
     * tree -- BFS order, at most [COMPACT_SOURCE_MAX_NODES]
     * nodes, depth at most [COMPACT_SOURCE_MAX_DEPTH], exactly
     * as captureSnapshot collects it -- plus whether that
     * source was complete. Find-act fingerprints/renders over
     * this subset so expectFingerprint from a compact snapshot
     * is comparable even on screens past the compact caps.
     */
    fun compactSource(
        nodes: List<SnapshotNode>,
    ): Pair<List<SnapshotNode>, Boolean> {
        if (nodes.isEmpty()) return nodes to true
        val children = HashMap<Int, MutableList<SnapshotNode>>()
        for (node in nodes) {
            node.parent?.let { parent ->
                children.getOrPut(parent) { mutableListOf() }.add(node)
            }
        }
        val root = nodes.firstOrNull { it.parent == null }
            ?: return nodes to true
        val kept = mutableListOf<SnapshotNode>()
        var truncated = false
        val queue = ArrayDeque<Pair<SnapshotNode, Int>>()
        queue.addLast(root to 0)
        val seen = mutableSetOf<Int>()
        while (queue.isNotEmpty()) {
            if (kept.size >= COMPACT_SOURCE_MAX_NODES) {
                truncated = true
                break
            }
            val (node, depth) = queue.removeFirst()
            if (!seen.add(node.index)) continue
            kept += node
            val kids = children[node.index].orEmpty()
            if (depth >= COMPACT_SOURCE_MAX_DEPTH) {
                if (kids.isNotEmpty()) truncated = true
                continue
            }
            kids.forEach { queue.addLast(it to depth + 1) }
        }
        return kept to !truncated
    }

    /** Fingerprint comparable with a compact snapshot (B1). */
    fun compactFingerprint(
        app: String?,
        window: String?,
        nodes: List<SnapshotNode>,
    ): String {
        val (source, complete) = compactSource(nodes)
        return fingerprint(
            app, window, elements(source, app),
            sensitiveOmitted(source), sourceComplete = complete,
        )
    }

    /** First 16 hex of SHA-256 over the full normalized value. */
    fun textHash(value: String): String = hex(
        MessageDigest.getInstance("SHA-256")
            .digest(normalize(value).toByteArray(Charsets.UTF_8)),
    ).take(TEXT_HASH_HEX_CHARS)

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    /**
     * Render the compact answer, trimmed to [MAX_ELEMENTS]
     * elements and [MAX_BYTES] UTF-8 bytes for the whole answer,
     * whichever bites first. Trimming keeps semantic IDs, fields,
     * scrollable elements and unique (viewId, role) pairs first,
     * then the rest in node order; output stays in node order and
     * any cut is announced with truncated/omitted (CS-5).
     * [sinceFingerprint] equal to the current fingerprint yields
     * the one-line unchanged answer.
     */
    fun render(
        app: String?,
        window: String?,
        nodes: List<SnapshotNode>,
        sourceComplete: Boolean,
        sinceFingerprint: String? = null,
    ): JSONObject {
        // B2: render defends the whole-answer cap for arbitrary
        // app/window inputs; fingerprint covers the bounded
        // values actually rendered.
        val boundedApp = boundedApp(app)
        val boundedWindow = boundedWindow(window)
        val all = elements(nodes, boundedApp)
        val omittedSensitive = sensitiveOmitted(nodes)
        val print = fingerprint(
            boundedApp, boundedWindow, all, omittedSensitive,
            sourceComplete = sourceComplete,
        )
        if (sinceFingerprint != null && sinceFingerprint == print) {
            return JSONObject()
                .put("compact", true)
                .put("unchanged", true)
                .put("foregroundPackage", boundedApp ?: JSONObject.NULL)
                .put("fingerprint", print)
        }
        val kept = trim(
            boundedApp, boundedWindow, print, all,
            omittedSensitive, sourceComplete,
        )
        return answer(
            boundedApp, boundedWindow, print, kept,
            all.size - kept.size, omittedSensitive, sourceComplete,
        )
    }

    private fun trim(
        app: String?,
        window: String?,
        print: String,
        all: List<CompactElement>,
        omittedSensitive: Boolean,
        sourceComplete: Boolean,
    ): List<CompactElement> {
        if (all.size <= MAX_ELEMENTS &&
            answerBytes(app, window, print, all, 0, omittedSensitive, sourceComplete) <= MAX_BYTES
        ) {
            return all
        }
        val viewRoleCounts = all.groupingBy { it.viewId to it.role }
            .eachCount()
        fun priority(element: CompactElement): Int = when {
            element.semanticId != null -> 0
            element.role == CompactRole.FIELD -> 1
            CompactAction.SCROLL in element.can -> 2
            element.viewId != null &&
                viewRoleCounts[element.viewId to element.role] == 1 -> 3
            else -> 4
        }
        val ranked = all.sortedWith(
            compareBy<CompactElement> { priority(it) }
                .thenBy { it.nodeIndex },
        )
        val kept = mutableListOf<CompactElement>()
        for (candidate in ranked) {
            if (kept.size >= MAX_ELEMENTS) break
            val trial = (kept + candidate).sortedBy { it.nodeIndex }
            val omitted = all.size - trial.size
            if (answerBytes(
                    app, window, print, trial, omitted,
                    omittedSensitive, sourceComplete,
                ) <= MAX_BYTES
            ) {
                kept += candidate
            }
        }
        return kept.sortedBy { it.nodeIndex }
    }

    private fun answerBytes(
        app: String?,
        window: String?,
        print: String,
        kept: List<CompactElement>,
        omitted: Int,
        omittedSensitive: Boolean,
        sourceComplete: Boolean,
    ): Int = answer(
        app, window, print, kept, omitted, omittedSensitive, sourceComplete,
    ).toString().toByteArray(Charsets.UTF_8).size

    private fun answer(
        app: String?,
        window: String?,
        print: String,
        kept: List<CompactElement>,
        omitted: Int,
        omittedSensitive: Boolean,
        sourceComplete: Boolean,
    ): JSONObject {
        val elements = JSONArray()
        for (element in kept) {
            elements.put(elementJson(element))
        }
        val out = JSONObject()
            .put("compact", true)
            .put("foregroundPackage", app ?: JSONObject.NULL)
        if (!window.isNullOrEmpty()) out.put("window", window)
        out.put("fingerprint", print)
            .put("elements", elements)
        if (omittedSensitive) out.put("sensitiveOmitted", true)
        if (!sourceComplete) out.put("sourceTruncated", true)
        if (omitted > 0) {
            out.put("truncated", true).put("omitted", omitted)
        }
        return out
    }

    /**
     * One element in wire shape. Also the PA4 candidate shape
     * (without id when [includeId] is false). Text and
     * description are cut at [MAX_TEXT_CHARS] without splitting a
     * surrogate pair; a cut adds textCut plus textHash over the
     * full label (or full description when there is no label).
     */
    fun elementJson(
        element: CompactElement,
        includeId: Boolean = true,
    ): JSONObject {
        val out = JSONObject()
        if (includeId) out.put("id", "e${element.nodeIndex}")
        out.put("role", element.role.wire)
        element.semanticId?.let { out.put("semanticId", it) }
        element.viewId?.let { out.put("viewId", it) }
        var cut = false
        element.label?.let { label ->
            val (text, wasCut) = cutText(label)
            out.put("text", text)
            cut = cut || wasCut
        }
        element.contentDescription?.let { description ->
            val (text, wasCut) = cutText(description)
            out.put("contentDescription", text)
            cut = cut || wasCut
        }
        if (cut) {
            out.put("textCut", true)
            val full = element.label ?: element.contentDescription
            if (full != null) out.put("textHash", textHash(full))
        }
        element.hint?.let { hint ->
            val (text, wasCut) = cutText(hint)
            out.put("hint", text)
            if (wasCut) out.put("hintCut", true)
        }
        if (element.can.isNotEmpty()) {
            out.put(
                "can",
                JSONArray(element.can.map { it.wire }),
            )
        }
        if (element.state.isNotEmpty()) {
            out.put(
                "state",
                JSONArray(element.state.map { it.wire }),
            )
        }
        element.hasText?.let { out.put("hasText", it) }
        return out
    }

    private fun cutText(value: String): Pair<String, Boolean> {
        if (value.length <= MAX_TEXT_CHARS) return value to false
        var end = MAX_TEXT_CHARS
        if (Character.isHighSurrogate(value[end - 1])) end -= 1
        return value.substring(0, end) to true
    }

    /**
     * Semantic-snapshot adapter: parentless nodes from the
     * finished, redacted launcher snapshot JSON. An EditText
     * whose text was nulled (password transformation or label
     * redaction) is sensitive and omitted; redacted semantic IDs
     * are sensitive too. Field content from the JSON is read only
     * for hasText, exactly as in [elements].
     */
    fun semanticNodes(snapshot: JSONObject): List<SnapshotNode> {
        val nodes = snapshot.optJSONArray("nodes") ?: JSONArray()
        return (0 until nodes.length()).mapNotNull { position ->
            val node = nodes.optJSONObject(position) ?: return@mapNotNull null
            val semanticId = node.optString("semanticId")
                .ifEmpty { null }
            val className = node.optString("className").ifEmpty { null }
            val role = node.optString("role")
            val editable = role == "textInput" ||
                className?.substringAfterLast('.')?.endsWith("EditText") == true
            val text = if (node.isNull("text")) {
                null
            } else {
                node.optString("text")
            }
            val redactedId = semanticId != null && (
                semanticId == "launcher:agentCard:redacted" ||
                    semanticId == "policy:redacted" ||
                    semanticId == "launcher:hiddenApp:redacted"
                )
            // Dock/suggestion labels redact to null text+desc
            // under an opaque slot ID; announce via
            // sensitiveOmitted instead of a blank element (B5).
            val blankDockSlot = semanticId != null &&
                (semanticId.startsWith("launcher:dock:") ||
                    semanticId.startsWith("launcher:suggestion:") ||
                    semanticId.startsWith(
                        "launcher:drawerSuggestion:",
                    )) &&
                text == null &&
                (node.isNull("contentDescription") ||
                    node.optString("contentDescription").isEmpty())
            SnapshotNode(
                index = position,
                parent = null,
                semanticId = semanticId,
                viewId = node.optString("resourceId").ifEmpty { null },
                className = className,
                text = text,
                contentDescription = if (node.isNull("contentDescription")) {
                    null
                } else {
                    node.optString("contentDescription")
                },
                hint = null,
                showingHint = false,
                clickable = node.optBoolean("clickable"),
                longClickable = false,
                editable = editable,
                scrollable = role == "scrollContainer",
                checkable = !node.isNull("checked"),
                enabled = node.optBoolean("enabled", true),
                checked = node.optBoolean("checked"),
                selected = false,
                focused = false,
                sensitive = redactedId || blankDockSlot ||
                    (editable && text == null),
                visible = node.optBoolean("visible", true),
            )
        }
    }

    /**
     * Snapshot dispatch branch shared by both snapshot tools
     * (B4 golden): without compact:true the full answer is
     * returned untouched, byte for byte (CS-2).
     */
    fun snapshotAnswer(
        request: JSONObject,
        full: () -> JSONObject,
        compact: () -> JSONObject,
    ): JSONObject =
        if (request.optBoolean("compact")) compact() else full()

    /**
     * Validate compact/sinceFingerprint arguments. Called only
     * after authorization, so a denied caller learns nothing from
     * validation order. Returns (compact, sinceFingerprint).
     */
    fun validateArgs(request: JSONObject): Pair<Boolean, String?> {
        // Explicit JSON null counts as absent: clients that
        // serialize optional fields as null keep working (B4).
        val compactValue = request.opt("compact")
            .takeUnless { it == JSONObject.NULL }
        if (compactValue != null && compactValue !is Boolean) {
            throw DikcizAutomationRequestException(
                "validation_failed", "compact must be a boolean",
            )
        }
        val compact = compactValue == true
        val since = request.opt("sinceFingerprint")
            .takeUnless { it == JSONObject.NULL }
        if (since == null) return compact to null
        if (!compact) {
            throw DikcizAutomationRequestException(
                "validation_failed",
                "sinceFingerprint requires compact=true",
            )
        }
        if (since !is String ||
            since.length != FINGERPRINT_HEX_CHARS ||
            since.any { it !in '0'..'9' && it !in 'a'..'f' }
        ) {
            throw DikcizAutomationRequestException(
                "validation_failed",
                "sinceFingerprint must be 32 lowercase hex characters",
            )
        }
        return compact to since
    }
}
