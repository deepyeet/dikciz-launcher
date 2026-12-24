package org.fossify.home.dikciz

import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * PA3 compact snapshot: caps, no field content, sensitive
 * omission, fingerprint stability, CS-1 property over random
 * trees. Invented screens only.
 */
class DikcizCompactSnapshotTest {
    private fun node(
        index: Int,
        parent: Int? = null,
        semanticId: String? = null,
        viewId: String? = null,
        className: String? = null,
        text: String? = null,
        contentDescription: String? = null,
        hint: String? = null,
        showingHint: Boolean = false,
        clickable: Boolean = false,
        longClickable: Boolean = false,
        editable: Boolean = false,
        scrollable: Boolean = false,
        checkable: Boolean = false,
        enabled: Boolean = true,
        checked: Boolean = false,
        selected: Boolean = false,
        focused: Boolean = false,
        sensitive: Boolean = false,
        visible: Boolean = true,
    ) = SnapshotNode(
        index, parent, semanticId, viewId, className, text,
        contentDescription, hint, showingHint, clickable,
        longClickable, editable, scrollable, checkable, enabled,
        checked, selected, focused, sensitive, visible,
    )

    private fun render(
        nodes: List<SnapshotNode>,
        app: String? = "com.example.messenger",
        window: String? = "Chats",
        sourceComplete: Boolean = true,
        since: String? = null,
    ): JSONObject = DikcizCompactSnapshot.render(
        app, window, nodes, sourceComplete, since,
    )

    private fun elementsOf(answer: JSONObject): List<JSONObject> {
        val array = answer.getJSONArray("elements")
        return (0 until array.length()).map { array.getJSONObject(it) }
    }

    @Test
    fun rowLabelJoinsThreeChildTexts() {
        val nodes = listOf(
            node(0, viewId = "com.example.messenger:id/row", clickable = true, longClickable = true),
            node(1, parent = 0, text = "Anna Example"),
            node(2, parent = 0, text = "See you at eight"),
            node(3, parent = 0, text = "19:42"),
        )
        val elements = elementsOf(render(nodes))
        assertEquals(1, elements.size)
        assertEquals(
            "Anna Example · See you at eight · 19:42",
            elements[0].getString("text"),
        )
        assertEquals("row", elements[0].getString("viewId"))
        assertEquals(
            listOf("tap", "longPress"),
            elements[0].getJSONArray("can").let { array ->
                (0 until array.length()).map { array.getString(it) }
            },
        )
    }

    @Test
    fun rowLabelExcludesUsableButtonAndFieldInside() {
        val nodes = listOf(
            node(0, clickable = true),
            node(1, parent = 0, text = "Title"),
            node(
                2, parent = 0, className = "android.widget.Button",
                text = "INNER-BUTTON-MARKER", clickable = true,
            ),
            node(3, parent = 2, text = "BUTTON-CHILD-MARKER"),
            node(
                4, parent = 0, className = "android.widget.EditText",
                text = "FIELD-CONTENT-MARKER", hint = "Type",
                editable = true,
            ),
            node(5, parent = 0, text = "Subtitle"),
        )
        val answer = render(nodes)
        val row = elementsOf(answer).first { it.getString("id") == "e0" }
        assertEquals("Title · Subtitle", row.getString("text"))
        assertFalse(answer.toString().contains("FIELD-CONTENT-MARKER"))
        assertFalse(answer.toString().contains("BUTTON-CHILD-MARKER"))
    }

    @Test
    fun rowLabelCapsAtThreePieces() {
        val nodes = listOf(node(0, clickable = true)) +
            (1..5).map { node(it, parent = 0, text = "piece$it") }
        val row = elementsOf(render(nodes)).single()
        assertEquals("piece1 · piece2 · piece3", row.getString("text"))
    }

    @Test
    fun ownTextAndDescriptionWinOverDescendants() {
        val nodes = listOf(
            node(0, clickable = true, text = "Own"),
            node(1, parent = 0, text = "Child"),
            node(
                2, clickable = true,
                contentDescription = "Described",
            ),
            node(3, parent = 2, text = "Other child"),
        )
        val elements = elementsOf(render(nodes))
        assertEquals("Own", elements[0].getString("text"))
        assertFalse(elements[1].has("text"))
        assertEquals(
            "Described",
            elements[1].getString("contentDescription"),
        )
    }

    @Test
    fun sensitiveNodesOmittedWithMarkerOnly() {
        // Normal, numeric, visible and web password shapes all
        // arrive as sensitive=true from the adapters; the pure
        // layer must omit every one and leak neither content nor
        // length.
        val marker = "SECRET-MARKER-12345"
        val nodes = listOf(
            node(0, clickable = true, text = "Login"),
            node(
                1, className = "android.widget.EditText",
                text = marker, editable = true, sensitive = true,
            ),
            node(
                2, className = "android.widget.EditText",
                text = "987654", editable = true, sensitive = true,
            ),
            node(
                3, className = "android.webkit.WebView",
                text = marker, sensitive = true, clickable = true,
            ),
        )
        val answer = render(nodes)
        assertTrue(answer.getBoolean("sensitiveOmitted"))
        assertEquals(1, elementsOf(answer).size)
        val wire = answer.toString()
        assertFalse(wire.contains(marker))
        assertFalse(wire.contains("987654"))
        // Length non-leak: the only marker is the boolean and
        // the fingerprint stays fixed-width (a substring check
        // for the length digits would false-positive on hex).
        assertEquals(32, answer.getString("fingerprint").length)
    }

    @Test
    fun fieldContentNeverAppearsOnlyHasText() {
        val marker = "DRAFT-CONTENT-MARKER"
        val nodes = listOf(
            node(
                0, className = "android.widget.EditText",
                viewId = "com.example.messenger:id/entry",
                text = marker, hint = "Message", editable = true,
            ),
            node(
                1, className = "android.widget.EditText",
                text = "Message", hint = "Message", editable = true,
                showingHint = true,
            ),
            node(
                2, className = "android.widget.EditText",
                text = "", hint = "Search", editable = true,
            ),
        )
        val answer = render(nodes)
        assertFalse(answer.toString().contains(marker))
        val fields = elementsOf(answer)
        assertEquals(3, fields.size)
        assertTrue(fields[0].getBoolean("hasText"))
        assertEquals("Message", fields[0].getString("hint"))
        assertFalse(fields[0].has("text"))
        assertFalse(fields[1].getBoolean("hasText"))
        assertFalse(fields[2].getBoolean("hasText"))
    }

    @Test
    fun rolesByClassPriority() {
        val nodes = listOf(
            node(0, className = "android.widget.EditText", editable = true),
            node(1, className = "android.widget.Switch", checkable = true, clickable = true, checked = true),
            node(2, className = "android.widget.CheckBox", checkable = true, clickable = true),
            node(3, className = "android.widget.RadioButton", checkable = true, clickable = true),
            node(4, className = "com.example.Tab", clickable = true),
            node(5, className = "androidx.recyclerview.widget.RecyclerView", scrollable = true),
            node(6, className = "android.widget.Button", text = "Go", clickable = true),
            node(7, className = "android.widget.ImageButton", contentDescription = "Send", clickable = true),
            node(8, className = "android.widget.ImageView", clickable = true),
            node(9, clickable = true, text = "Row"),
        )
        val roles = elementsOf(render(nodes)).map { it.getString("role") }
        assertEquals(
            listOf(
                "field", "switch", "checkbox", "radio", "tab",
                "list", "button", "button", "image", "item",
            ),
            roles,
        )
        val switch = elementsOf(render(nodes))[1]
        assertEquals(
            "checked",
            switch.getJSONArray("state").getString(0),
        )
        val checkbox = elementsOf(render(nodes))[2]
        assertEquals(
            "unchecked",
            checkbox.getJSONArray("state").getString(0),
        )
    }

    @Test
    fun disabledIncludedWithState() {
        val nodes = listOf(
            node(
                0, className = "android.widget.ImageButton",
                contentDescription = "Send", clickable = true,
                enabled = false,
            ),
        )
        val element = elementsOf(render(nodes)).single()
        assertEquals(
            "disabled",
            element.getJSONArray("state").getString(0),
        )
    }

    @Test
    fun viewIdShorteningAndLengthCap() {
        val nodes = listOf(
            node(0, viewId = "com.example.messenger:id/send", clickable = true),
            node(1, viewId = "com.other.app:id/send", clickable = true),
            node(2, viewId = "x".repeat(121), clickable = true),
        )
        val elements = elementsOf(render(nodes))
        assertEquals("send", elements[0].getString("viewId"))
        assertEquals("com.other.app:id/send", elements[1].getString("viewId"))
        assertFalse(elements[2].has("viewId"))
    }

    @Test
    fun longTextCutWithHashSurrogateSafe() {
        val long = "a".repeat(79) + "😀" + "tail beyond the cut"
        val nodes = listOf(node(0, clickable = true, text = long))
        val element = elementsOf(render(nodes)).single()
        assertTrue(element.getBoolean("textCut"))
        assertEquals(
            DikcizCompactSnapshot.textHash(long),
            element.getString("textHash"),
        )
        val cut = element.getString("text")
        assertTrue(cut.length <= 80)
        assertFalse(Character.isHighSurrogate(cut.last()))
        // Valid JSON round trip.
        JSONObject(render(nodes).toString())
    }

    @Test
    fun twoHundredRowsKeepSendWithinCaps() {
        val nodes = mutableListOf<SnapshotNode>()
        var index = 0
        repeat(200) { row ->
            nodes += node(
                index++, viewId = "com.example.messenger:id/row",
                clickable = true, text = "Conversation $row with a fairly long preview line",
            )
        }
        nodes += node(
            index, className = "android.widget.ImageButton",
            viewId = "com.example.messenger:id/send",
            contentDescription = "Send", clickable = true,
        )
        val answer = render(nodes)
        val bytes = answer.toString().toByteArray(Charsets.UTF_8).size
        assertTrue("bytes=$bytes", bytes <= DikcizCompactSnapshot.MAX_BYTES)
        val elements = elementsOf(answer)
        assertTrue(elements.size <= DikcizCompactSnapshot.MAX_ELEMENTS)
        assertTrue(
            elements.any {
                it.optString("contentDescription") == "Send"
            },
        )
        assertTrue(answer.getBoolean("truncated"))
        assertEquals(201 - elements.size, answer.getInt("omitted"))
    }

    @Test
    fun emojiAndChineseAtByteLimitStayValid() {
        val nodes = (0 until 200).map { row ->
            node(
                row, clickable = true,
                text = "会話 $row 😀😀😀 テストメッセージのプレビューです",
            )
        }
        val answer = render(nodes)
        val bytes = answer.toString().toByteArray(Charsets.UTF_8).size
        assertTrue("bytes=$bytes", bytes <= DikcizCompactSnapshot.MAX_BYTES)
        JSONObject(answer.toString())
    }

    @Test
    fun sourceTruncatedAnnounced() {
        val answer = render(
            listOf(node(0, clickable = true, text = "Row")),
            sourceComplete = false,
        )
        assertTrue(answer.getBoolean("sourceTruncated"))
    }

    @Test
    fun fingerprintStableAcrossMoveAndFocus() {
        val base = listOf(
            node(0, clickable = true, text = "Anna"),
            node(1, clickable = true, text = "Ben"),
        )
        val moved = listOf(
            node(5, clickable = true, text = "Anna"),
            node(9, clickable = true, text = "Ben", focused = true),
        )
        assertEquals(
            render(base).getString("fingerprint"),
            render(moved).getString("fingerprint"),
        )
    }

    @Test
    fun fingerprintChangesOnContentStateAppAndCount() {
        val base = listOf(node(0, clickable = true, text = "Anna"))
        val print = render(base).getString("fingerprint")
        assertNotEquals(
            print,
            render(listOf(node(0, clickable = true, text = "Anna!")))
                .getString("fingerprint"),
        )
        assertNotEquals(
            print,
            render(
                listOf(
                    node(0, clickable = true, text = "Anna", enabled = false),
                ),
            ).getString("fingerprint"),
        )
        assertNotEquals(
            print,
            render(base, app = "com.example.other")
                .getString("fingerprint"),
        )
        assertNotEquals(
            print,
            render(base + node(1, clickable = true, text = "Ben"))
                .getString("fingerprint"),
        )
        // Change beyond char 80 still changes the fingerprint.
        val longA = "a".repeat(90) + "x"
        val longB = "a".repeat(90) + "y"
        assertNotEquals(
            render(listOf(node(0, clickable = true, text = longA)))
                .getString("fingerprint"),
            render(listOf(node(0, clickable = true, text = longB)))
                .getString("fingerprint"),
        )
    }

    @Test
    fun fingerprintIgnoresFieldContentButTracksHasText() {
        fun field(text: String) = listOf(
            node(
                0, className = "android.widget.EditText",
                text = text, hint = "Message", editable = true,
            ),
        )
        assertEquals(
            render(field("hello")).getString("fingerprint"),
            render(field("goodbye")).getString("fingerprint"),
        )
        assertNotEquals(
            render(field("hello")).getString("fingerprint"),
            render(field("")).getString("fingerprint"),
        )
    }

    @Test
    fun cutListFingerprintTracksCutPart() {
        fun rows(lastText: String): List<SnapshotNode> =
            (0 until 200).map { row ->
                node(
                    row, clickable = true,
                    text = if (row == 199) lastText else "Row $row",
                )
            }
        assertNotEquals(
            render(rows("Last A")).getString("fingerprint"),
            render(rows("Last B")).getString("fingerprint"),
        )
    }

    @Test
    fun sinceFingerprintUnchangedAndChanged() {
        val nodes = listOf(node(0, clickable = true, text = "Anna"))
        val print = render(nodes).getString("fingerprint")
        val unchanged = render(nodes, since = print)
        assertTrue(unchanged.getBoolean("unchanged"))
        assertEquals(print, unchanged.getString("fingerprint"))
        assertFalse(unchanged.has("elements"))
        val changed = render(
            listOf(node(0, clickable = true, text = "Ben")),
            since = print,
        )
        assertFalse(changed.has("unchanged"))
        assertTrue(changed.has("elements"))
    }

    @Test
    fun validateArgsRejectsMalformed() {
        assertEquals(
            true to null,
            DikcizCompactSnapshot.validateArgs(
                JSONObject().put("compact", true),
            ),
        )
        for (bad in listOf(
            JSONObject().put("sinceFingerprint", "a".repeat(32)),
            JSONObject().put("compact", true)
                .put("sinceFingerprint", "xyz"),
            JSONObject().put("compact", true)
                .put("sinceFingerprint", "A".repeat(32)),
            JSONObject().put("compact", "yes"),
        )) {
            try {
                DikcizCompactSnapshot.validateArgs(bad)
                fail("expected validation failure for $bad")
            // detekt: expected refusal is the assertion
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals("validation_failed", expected.code)
            }
        }
    }

    @Test
    fun normalizeCollapsesWhitespaceAndNbsp() {
        assertEquals(
            "a b c",
            DikcizCompactSnapshot.normalize("  a\u00A0\u00A0b\t\nc  "),
        )
        // NFC: e + combining acute equals precomposed.
        assertEquals(
            DikcizCompactSnapshot.normalize("café"),
            DikcizCompactSnapshot.normalize("café"),
        )
    }

    @Test
    fun semanticAdapterRedactsAndOmitsPassword() {
        val snapshot = JSONObject()
            .put("screen", "home")
            .put("selectedPageId", "page-1")
            .put(
                "nodes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("semanticId", "launcher:page-search")
                            .put("resourceId", "search")
                            .put("role", "button")
                            .put("className", "android.widget.Button")
                            .put("enabled", true)
                            .put("checked", JSONObject.NULL)
                            .put("clickable", true)
                            .put("visible", true)
                            .put("contentDescription", "Search")
                            .put("text", "Search"),
                    )
                    .put(
                        JSONObject()
                            .put("semanticId", "settings:token")
                            .put("role", "textInput")
                            .put("className", "android.widget.EditText")
                            .put("enabled", true)
                            .put("checked", JSONObject.NULL)
                            .put("clickable", true)
                            .put("visible", true)
                            .put("contentDescription", JSONObject.NULL)
                            .put("text", JSONObject.NULL),
                    )
                    .put(
                        JSONObject()
                            .put("semanticId", "launcher:hiddenApp:redacted")
                            .put("role", "button")
                            .put("className", "android.widget.Button")
                            .put("enabled", true)
                            .put("checked", JSONObject.NULL)
                            .put("clickable", true)
                            .put("visible", true)
                            .put("contentDescription", JSONObject.NULL)
                            .put("text", JSONObject.NULL),
                    ),
            )
        val nodes = DikcizCompactSnapshot.semanticNodes(snapshot)
        val answer = DikcizCompactSnapshot.render(
            "eu.psyb0t.dikciz.launcher", "page-1", nodes, true,
        )
        assertTrue(answer.getBoolean("sensitiveOmitted"))
        val elements = elementsOf(answer)
        assertEquals(1, elements.size)
        assertEquals(
            "launcher:page-search",
            elements[0].getString("semanticId"),
        )
    }

    @Test
    fun propertyCompactNeverShowsMoreThanFull() {
        // CS-1: every string in the compact answer (except the
        // fingerprint/hash/id machinery) must come from a
        // non-sensitive, visible node the full snapshot showed;
        // field content and sensitive text never appear.
        val random = Random(95001)
        repeat(500) { trial ->
            val count = random.nextInt(1, 60)
            val nodes = (0 until count).map { index ->
                val sensitive = random.nextInt(6) == 0
                val editable = random.nextInt(5) == 0
                node(
                    index,
                    parent = if (index == 0) {
                        null
                    } else {
                        random.nextInt(index)
                    },
                    viewId = if (random.nextBoolean()) {
                        "com.example:id/v${random.nextInt(4)}"
                    } else {
                        null
                    },
                    className = if (editable) {
                        "android.widget.EditText"
                    } else {
                        "android.view.View"
                    },
                    text = "t$trial-$index-${random.nextInt(1000)}",
                    contentDescription = if (random.nextBoolean()) {
                        "d$trial-$index"
                    } else {
                        null
                    },
                    hint = if (editable) "hint$index" else null,
                    clickable = random.nextBoolean(),
                    editable = editable,
                    scrollable = random.nextInt(7) == 0,
                    sensitive = sensitive,
                    visible = random.nextInt(8) != 0,
                )
            }
            val answer = render(nodes)
            val wire = answer.toString()
            val bytes = wire.toByteArray(Charsets.UTF_8).size
            assertTrue("trial $trial bytes=$bytes", bytes <= 8_192)
            for (candidate in nodes) {
                val text = candidate.text ?: continue
                if (candidate.sensitive || candidate.editable ||
                    !candidate.visible
                ) {
                    assertFalse(
                        "trial $trial leaked $text",
                        wire.contains(text),
                    )
                }
            }
            val elements = elementsOf(answer)
            assertTrue(elements.size <= 120)
            if (answer.has("omitted")) {
                assertTrue(answer.getBoolean("truncated"))
            }
        }
    }

    @Test
    fun fixtureMessengerScreenCapsAndReportsSize() {
        val stream = javaClass.getResourceAsStream(
            "/compact-snapshot-fixtures-v1.json",
        ) ?: error("fixture missing")
        val document = JSONObject(
            String(stream.readAllBytes(), Charsets.UTF_8),
        )
        val array = document.getJSONArray("nodes")
        val nodes = (0 until array.length()).map { position ->
            val raw = array.getJSONObject(position)
            fun string(key: String): String? =
                if (raw.isNull(key)) null else raw.optString(key).ifEmpty { null }
            node(
                index = raw.optInt("index", position),
                parent = if (raw.has("parent")) raw.getInt("parent") else null,
                semanticId = string("semanticId"),
                viewId = string("viewId"),
                className = string("className"),
                text = string("text"),
                contentDescription = string("contentDescription"),
                hint = string("hint"),
                clickable = raw.optBoolean("clickable"),
                longClickable = raw.optBoolean("longClickable"),
                editable = raw.optBoolean("editable"),
                scrollable = raw.optBoolean("scrollable"),
                enabled = raw.optBoolean("enabled", true),
            )
        }
        // Full-snapshot-sized rendering of the same tree for the
        // before/after report in PA345-GATE.md.
        val fullBytes = document.toString()
            .toByteArray(Charsets.UTF_8).size
        val answer = render(
            nodes,
            app = document.getString("app"),
            window = document.getString("window"),
        )
        val compactBytes = answer.toString()
            .toByteArray(Charsets.UTF_8).size
        println(
            "compact fixture: full=$fullBytes compact=$compactBytes " +
                "elements=${elementsOf(answer).size} " +
                "omitted=${answer.optInt("omitted")}",
        )
        assertTrue(compactBytes <= DikcizCompactSnapshot.MAX_BYTES)
        assertTrue(fullBytes > compactBytes * 4)
        assertTrue(
            elementsOf(answer).any {
                it.optString("contentDescription") == "Send"
            },
        )
        assertTrue(
            elementsOf(answer).any { it.optString("role") == "field" },
        )
    }

    @Test
    fun projectionAndAckKeepTruncationScalars() {
        // IF-06: _fields/_ack must never drop these.
        val result = JSONObject()
            .put("compact", true)
            .put("truncated", true)
            .put("omitted", 14)
            .put("sourceTruncated", true)
            .put("sensitiveOmitted", true)
            .put("status", "ambiguous")
            .put("acted", false)
            .put("checkpoints", 2)
            .put("lastActionVerified", false)
            .put("elements", JSONArray())
        val projected = DikcizFieldProjection.project(
            result, listOf("compact"),
        )
        for (key in listOf(
            "truncated", "omitted", "sourceTruncated",
            "sensitiveOmitted", "status", "acted",
            "checkpoints", "lastActionVerified",
        )) {
            assertTrue("projected keeps $key", projected.has(key))
        }
        val ack = DikcizSlimAck.slim(result)
        val fields = ack.getJSONObject("fields")
        for (key in listOf(
            "truncated", "omitted", "sourceTruncated",
            "sensitiveOmitted", "status", "acted",
            "checkpoints", "lastActionVerified",
        )) {
            assertTrue("ack keeps $key", fields.has(key))
        }
    }

    @Test
    fun compactArgsAreOptionalKeysOnBothSnapshots() {
        for (type in listOf(
            DikcizAutomationControlPlane.TYPE_SNAPSHOT,
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_SNAPSHOT,
        )) {
            val allowed = DikcizAutomationControlPlane.COMMAND_KEYS
                .getValue(type)
            assertTrue(allowed.contains("compact"))
            assertTrue(allowed.contains("sinceFingerprint"))
            val required = DikcizAutomationControlPlane
                .COMMAND_REQUIRED_KEYS.getValue(type)
            assertFalse(required.contains("compact"))
        }
        // Without compact, validation is a no-op (CS-2 path).
        assertEquals(
            false to null,
            DikcizCompactSnapshot.validateArgs(JSONObject()),
        )
    }

    @Test
    fun fingerprintComparableAcrossBfsAndDfsAndCaps() {
        // B1: one nested tree; compact capture collects BFS
        // (capped), find-act walks DFS (complete). The compact
        // fingerprint and find-act's compactFingerprint over the
        // DFS list must agree, including past the 256 cap.
        // Tree: root -> 30 containers -> 30 buttons each.
        val dfs = mutableListOf<SnapshotNode>()
        dfs += node(0)
        var next = 1
        for (container in 0 until 30) {
            val containerIndex = next++
            dfs += node(containerIndex, parent = 0)
            for (button in 0 until 30) {
                dfs += node(
                    next++, parent = containerIndex,
                    text = "B$container-$button", clickable = true,
                )
            }
        }
        // Compact side: BFS subset, rendered as capture does.
        val (source, complete) =
            DikcizCompactSnapshot.compactSource(dfs)
        assertEquals(256, source.size)
        assertFalse(complete)
        val compactPrint = render(
            source, sourceComplete = complete,
        ).getString("fingerprint")
        // Find-act side: complete DFS list.
        assertEquals(
            compactPrint,
            DikcizCompactSnapshot.compactFingerprint(
                "com.example.messenger", "Chats", dfs,
            ),
        )
        // Order-insensitive even without the subset: shuffled
        // elements hash identically; duplicates still count.
        val elements = DikcizCompactSnapshot.elements(source, null)
        assertEquals(
            DikcizCompactSnapshot.fingerprint(
                "a", "w", elements, false,
            ),
            DikcizCompactSnapshot.fingerprint(
                "a", "w", elements.reversed(), false,
            ),
        )
        assertNotEquals(
            DikcizCompactSnapshot.fingerprint(
                "a", "w", elements, false,
            ),
            DikcizCompactSnapshot.fingerprint(
                "a", "w", elements + elements.first(), false,
            ),
        )
        // sourceComplete and null-vs-empty window are tracked.
        assertNotEquals(
            DikcizCompactSnapshot.fingerprint(
                "a", null, elements, false, sourceComplete = true,
            ),
            DikcizCompactSnapshot.fingerprint(
                "a", "", elements, false, sourceComplete = true,
            ),
        )
        assertNotEquals(
            DikcizCompactSnapshot.fingerprint(
                "a", "w", elements, false, sourceComplete = true,
            ),
            DikcizCompactSnapshot.fingerprint(
                "a", "w", elements, false, sourceComplete = false,
            ),
        )
    }

    @Test
    fun oversizedWindowAndAppStayWithinCap() {
        // B2: render defends the 8,192-byte cap for arbitrary
        // app/window inputs and bounds the rendered window.
        val answer = render(
            listOf(node(0, text = "Send", clickable = true)),
            app = "a".repeat(5_000),
            window = "w".repeat(20_000),
        )
        assertTrue(
            answer.toString().toByteArray(Charsets.UTF_8).size <=
                DikcizCompactSnapshot.MAX_BYTES,
        )
        assertEquals(80, answer.getString("window").length)
        assertEquals(
            255, answer.getString("foregroundPackage").length,
        )
        // Fingerprint is over the bounded values: an even
        // longer title with the same 80-char head is unchanged.
        val again = render(
            listOf(node(0, text = "Send", clickable = true)),
            app = "a".repeat(9_000),
            window = "w".repeat(30_000),
            since = answer.getString("fingerprint"),
        )
        assertTrue(again.getBoolean("unchanged"))
    }

    @Test
    fun hintCutAnnouncedAndBlankDockSlotSensitive() {
        // B5: hint cut carries hintCut; blank dock slot in the
        // semantic adapter announces sensitiveOmitted.
        val answer = render(
            listOf(
                node(
                    0, className = "android.widget.EditText",
                    hint = "h".repeat(200), editable = true,
                    clickable = true,
                ),
            ),
        )
        val field = elementsOf(answer).single()
        assertEquals(80, field.getString("hint").length)
        assertTrue(field.getBoolean("hintCut"))

        val snapshot = JSONObject().put(
            "nodes",
            JSONArray().put(
                JSONObject()
                    .put("semanticId", "launcher:dock:0")
                    .put("role", "button")
                    .put("className", "android.widget.ImageView")
                    .put("enabled", true)
                    .put("checked", JSONObject.NULL)
                    .put("clickable", true)
                    .put("visible", true)
                    .put("contentDescription", JSONObject.NULL)
                    .put("text", JSONObject.NULL),
            ),
        )
        val semantic = DikcizCompactSnapshot.render(
            "eu.psyb0t.dikciz.launcher", "page-1",
            DikcizCompactSnapshot.semanticNodes(snapshot), true,
        )
        assertTrue(semantic.getBoolean("sensitiveOmitted"))
        assertEquals(0, elementsOf(semantic).size)
    }

    @Test
    fun nonCompactGoldenByteIdenticalBothTools() {
        // B4 / CS-2 golden: without compact:true (absent,
        // false, or explicit null) both snapshot tools return
        // the invented full document byte for byte and never
        // take the compact branch.
        val fullAccessibility = JSONObject()
            .put("nodeCount", 2)
            .put("packageName", "com.example.messenger")
            .put("snapshotId", "snap-1")
            .put("truncated", false)
            .put("filtered", false)
            .put("windowId", 7)
            .put(
                "nodes",
                JSONArray()
                    .put(JSONObject().put("nodeId", "0").put("text", "Chats"))
                    .put(JSONObject().put("nodeId", "0.0").put("text", "Send")),
            )
        val fullSemantic = JSONObject()
            .put("screen", "home")
            .put("selectedPageId", "page-1")
            .put(
                "nodes",
                JSONArray().put(
                    JSONObject()
                        .put("semanticId", "launcher:page-search")
                        .put("text", "Search"),
                ),
            )
        for (request in listOf(
            JSONObject(),
            JSONObject().put("compact", false),
            JSONObject().put("compact", JSONObject.NULL),
            JSONObject()
                .put("compact", JSONObject.NULL)
                .put("sinceFingerprint", JSONObject.NULL),
        )) {
            assertEquals(
                false to null,
                DikcizCompactSnapshot.validateArgs(request),
            )
            for (full in listOf(fullAccessibility, fullSemantic)) {
                var compactTaken = false
                val answer = DikcizCompactSnapshot.snapshotAnswer(
                    request,
                    full = { JSONObject(full.toString()) },
                    compact = {
                        compactTaken = true
                        JSONObject()
                    },
                )
                assertFalse(compactTaken)
                assertEquals(full.toString(), answer.toString())
            }
        }
        // compact:true takes the compact branch.
        var compactTaken = false
        DikcizCompactSnapshot.snapshotAnswer(
            JSONObject().put("compact", true),
            full = { JSONObject() },
            compact = {
                compactTaken = true
                JSONObject()
            },
        )
        assertTrue(compactTaken)
        // Recorded CS-2 exception (IF-06): _fields projection
        // of a non-compact accessibility snapshot always keeps
        // truncated, a key the full answer already had.
        val projected = DikcizFieldProjection.project(
            JSONObject(fullAccessibility.toString()),
            listOf("nodeCount"),
        )
        assertTrue(projected.has("truncated"))
        assertTrue(projected.getBoolean("_projected"))
    }
}
