package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** PA4 exact matcher: zero/one/many, each field, no fuzzy. */
class DikcizFindMatcherTest {
    private fun node(
        index: Int,
        parent: Int? = null,
        viewId: String? = null,
        className: String? = null,
        text: String? = null,
        contentDescription: String? = null,
        clickable: Boolean = true,
        editable: Boolean = false,
        sensitive: Boolean = false,
    ) = SnapshotNode(
        index = index, parent = parent, semanticId = null,
        viewId = viewId, className = className, text = text,
        contentDescription = contentDescription, hint = null,
        showingHint = false, clickable = clickable,
        longClickable = false, editable = editable,
        scrollable = false, checkable = false, enabled = true,
        checked = false, selected = false, focused = false,
        sensitive = sensitive, visible = true,
    )

    private fun elements(nodes: List<SnapshotNode>) =
        DikcizCompactSnapshot.elements(nodes, APP)

    private fun query(
        viewId: String? = null,
        text: String? = null,
        textHash: String? = null,
        contentDescription: String? = null,
        role: CompactRole? = null,
    ) = FindQuery(viewId, text, textHash, contentDescription, role)

    @Test
    fun zeroOneMany() {
        val nodes = listOf(
            node(0, contentDescription = "Send"),
            node(1, contentDescription = "Attach"),
        )
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes), query(contentDescription = "Nope"), APP,
            ) is FindResult.None,
        )
        val one = DikcizFindMatcher.match(
            elements(nodes), query(contentDescription = "Send"), APP,
        )
        assertTrue(one is FindResult.One)
        val many = (0 until 9).map {
            node(it, contentDescription = "Send")
        }
        val several = DikcizFindMatcher.match(
            elements(many), query(contentDescription = "Send"), APP,
        ) as FindResult.Several
        assertEquals(9, several.count)
        assertEquals(8, several.candidates.size)
    }

    @Test
    fun eachFieldAloneAndCombined() {
        val nodes = listOf(
            node(
                0, viewId = "$APP:id/send",
                className = "android.widget.ImageButton",
                contentDescription = "Send",
            ),
            node(
                1, viewId = "$APP:id/send",
                className = "android.widget.Button", text = "Send",
            ),
        )
        // viewId alone: both.
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes), query(viewId = "send"), APP,
            ) is FindResult.Several,
        )
        // Full viewId form also matches.
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes), query(viewId = "$APP:id/send"), APP,
            ) is FindResult.Several,
        )
        // Two fields together: unique.
        val unique = DikcizFindMatcher.match(
            elements(nodes),
            query(viewId = "send", contentDescription = "Send"),
            APP,
        )
        assertTrue(unique is FindResult.One)
        // Role narrows.
        val byRole = DikcizFindMatcher.match(
            elements(nodes),
            query(text = "Send", role = CompactRole.BUTTON),
            APP,
        )
        assertTrue(byRole is FindResult.One)
    }

    @Test
    fun exactOnlyCaseAndPartial() {
        val nodes = listOf(node(0, text = "Send message"))
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes), query(text = "send message"), APP,
            ) is FindResult.None,
        )
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes), query(text = "Send"), APP,
            ) is FindResult.None,
        )
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes), query(text = "Send message"), APP,
            ) is FindResult.One,
        )
    }

    @Test
    fun unicodeNormalizationAndNbsp() {
        val nodes = listOf(
            node(0, text = "Café menu"),
        )
        // Combining form + NBSP in query, precomposed in tree.
        val result = DikcizFindMatcher.match(
            elements(nodes),
            query(text = "Café menu"),
            APP,
        )
        assertTrue(result is FindResult.One)
    }

    @Test
    fun threePieceRowLabelMatches() {
        val nodes = listOf(
            node(0),
            node(1, parent = 0, text = "Anna", clickable = false),
            node(2, parent = 0, text = "See you", clickable = false),
            node(3, parent = 0, text = "19:42", clickable = false),
        )
        val result = DikcizFindMatcher.match(
            elements(nodes),
            query(text = "Anna · See you · 19:42"),
            APP,
        )
        assertTrue(result is FindResult.One)
    }

    @Test
    fun longTextMatchesByHash() {
        val long = "x".repeat(120) + " unique tail"
        val nodes = listOf(node(0, text = long))
        val result = DikcizFindMatcher.match(
            elements(nodes),
            query(textHash = DikcizCompactSnapshot.textHash(long)),
            APP,
        )
        assertTrue(result is FindResult.One)
    }

    @Test
    fun nestedDuplicatesAreTwoMatches() {
        val nodes = listOf(
            node(0, contentDescription = "Send"),
            node(1, parent = 0, contentDescription = "Send"),
        )
        val result = DikcizFindMatcher.match(
            elements(nodes), query(contentDescription = "Send"), APP,
        ) as FindResult.Several
        assertEquals(2, result.count)
    }

    @Test
    fun passwordOnlyMatchIsNotFound() {
        val nodes = listOf(
            node(
                0, className = "android.widget.EditText",
                text = "hunter2", editable = true, sensitive = true,
            ),
        )
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes), query(text = "hunter2"), APP,
            ) is FindResult.None,
        )
        assertTrue(elements(nodes).isEmpty())
    }

    @Test
    fun matchesBeyondCompactCutStillAmbiguous() {
        val nodes = (0 until 200).map { index ->
            node(
                index,
                contentDescription = if (index >= 198) {
                    "Send"
                } else {
                    "Row $index"
                },
            )
        }
        val result = DikcizFindMatcher.match(
            elements(nodes), query(contentDescription = "Send"), APP,
        ) as FindResult.Several
        assertEquals(2, result.count)
    }

    @Test
    fun requestValidation() {
        fun request(json: String): FindActRequest =
            DikcizFindActRequest.parse(JSONObject(json), APP_LAUNCHER)
        val ok = request(
            """{"packageName":"$APP","find":{"contentDescription":"Send","role":"button"},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
        )
        assertEquals(3_000, ok.timeoutMs)
        val bad = listOf(
            // role alone insufficient
            """{"packageName":"$APP","find":{"role":"button"},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
            // empty text
            """{"packageName":"$APP","find":{"text":"  "},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
            // semanticId removed (IF-05): unknown field
            """{"packageName":"$APP","find":{"semanticId":"x"},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
            // launcher refused
            """{"packageName":"$APP_LAUNCHER","find":{"text":"x"},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
            // permission controller refused
            """{"packageName":"com.android.permissioncontroller","find":{"text":"x"},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
            // installer refused
            """{"packageName":"com.google.android.packageinstaller","find":{"text":"x"},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
            // unknown top field
            """{"packageName":"$APP","find":{"text":"x"},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"},"bogus":1}""",
            // scrollTo dropped
            """{"packageName":"$APP","find":{"text":"x"},"action":{"type":"scrollTo"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
            // setText without text
            """{"packageName":"$APP","find":{"text":"x"},"action":{"type":"setText"},"expect":{"kind":"foregroundPackage","packageName":"$APP"}}""",
            // expect required
            """{"packageName":"$APP","find":{"text":"x"},"action":{"type":"tap"}}""",
            // timeout out of range
            """{"packageName":"$APP","find":{"text":"x"},"action":{"type":"tap"},"expect":{"kind":"foregroundPackage","packageName":"$APP"},"timeoutMs":100}""",
        )
        for (json in bad) {
            try {
                request(json)
                fail("expected validation failure: $json")
            // detekt: expected refusal is the assertion
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals("validation_failed", expected.code)
            }
        }
    }

    @Test
    fun viewIdForeignPrefixQueryDoesNotMatch() {
        // A4: "<fg>:id/com.other:id/send" must not match the
        // foreign-id element com.other:id/send.
        val nodes = listOf(
            node(0, viewId = "com.other:id/send", text = "Send"),
        )
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes),
                query(viewId = "$APP:id/com.other:id/send"),
                APP,
            ) is FindResult.None,
        )
        assertTrue(
            DikcizFindMatcher.match(
                elements(nodes),
                query(viewId = "com.other:id/send"),
                APP,
            ) is FindResult.One,
        )
    }

    private companion object {
        const val APP = "com.example.messenger"
        const val APP_LAUNCHER = "eu.psyb0t.dikciz.launcher"
    }
}
