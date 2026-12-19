package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 0.75.0 unified widget size/options: one `size`/`options`
 * shape patched through widgetManage for every widget type.
 * Pure parsing/apply/codec coverage; grid collision checks
 * reuse the widgetResize placement engine in the activity.
 */
class DikcizWidgetOptionsTest {
    private val cell = DikcizGridRectangle(
        column = 0, row = 0, columnSpan = 8, rowSpan = 3,
    )

    private fun html(state: JSONObject = JSONObject()) = HtmlHomeWidget(
        id = "frequent", title = "Frequent", html = "<p>x</p>",
        state = state, enabled = true, cell = cell,
    )

    private fun app() = AppHomeWidget(
        id = "app", title = "App",
        component = "com.example/com.example.Main",
        enabled = true, cell = cell,
    )

    private fun group() = AppGroupHomeWidget(
        id = "group", title = "Group",
        components = listOf("com.example/com.example.Main"),
        enabled = true, cell = cell,
    )

    private fun suggestions() = SuggestionsHomeWidget(
        id = "suggestions", title = "Suggestions",
        enabled = true, cell = cell,
    )

    private fun provider() = ProviderHomeWidget(
        id = "provider", title = "Provider",
        provider = "com.example/com.example.Widget",
        appWidgetID = 7, enabled = true, cell = cell,
    )

    private fun scriptDashboard() = ScriptDashboardHomeWidget(
        id = "dashboard", title = "Dashboard",
        enabled = true, cell = cell,
    )

    private fun optionsPatch(json: String): DikcizWidgetOptionsPatch =
        DikcizWidgetOptionsCodec.parseOptionsPatch(
            JSONObject("""{"options":$json}"""), "widgetManage patch",
        )!!

    private fun assertInvalid(block: () -> Unit): String {
        try {
            block()
        } catch (exception: HomeConfigException) {
            return exception.message.orEmpty()
        }
        fail("expected HomeConfigException")
        return ""
    }

    @Test
    fun optionsPatchParsesPartialAndNullReset() {
        val patch = optionsPatch(
            """{"columns":6,"iconSizeDp":null,"showLabels":false}""",
        )
        assertTrue(patch.hasColumns)
        assertEquals(6, patch.columns)
        assertTrue(patch.hasIconSizeDp)
        assertNull(patch.iconSizeDp)
        assertEquals(false, patch.showLabels)

        val partial = optionsPatch("""{"iconSizeDp":40}""")
        assertFalse(partial.hasColumns)
        assertFalse(partial.hasShowLabels)
        assertEquals(40, partial.iconSizeDp)

        assertNull(
            DikcizWidgetOptionsCodec.parseOptionsPatch(
                JSONObject(), "widgetManage patch",
            ),
        )
    }

    @Test
    fun optionsPatchRejectsBadShapesAndRanges() {
        assertTrue(
            assertInvalid { optionsPatch("""{}""") }
                .contains("at least one"),
        )
        assertTrue(
            assertInvalid { optionsPatch("""{"columns":1}""") }
                .contains("columns"),
        )
        assertTrue(
            assertInvalid { optionsPatch("""{"columns":9}""") }
                .contains("2 through 8"),
        )
        assertTrue(
            assertInvalid { optionsPatch("""{"columns":2.5}""") }
                .contains("integer"),
        )
        assertTrue(
            assertInvalid { optionsPatch("""{"iconSizeDp":23}""") }
                .contains("24 through 96"),
        )
        assertTrue(
            assertInvalid { optionsPatch("""{"iconSizeDp":97}""") }
                .contains("iconSizeDp"),
        )
        assertTrue(
            assertInvalid { optionsPatch("""{"showLabels":"no"}""") }
                .contains("boolean"),
        )
        assertTrue(
            assertInvalid { optionsPatch("""{"density":2}""") }
                .contains("unknown key"),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.parseOptionsPatch(
                    JSONObject("""{"options":6}"""), "widgetManage patch",
                )
            }.contains("must be an object"),
        )
    }

    @Test
    fun sizePatchParsesPartialSpans() {
        val patch = DikcizWidgetOptionsCodec.parseSizePatch(
            JSONObject("""{"size":{"rowSpan":2}}"""), "widgetManage patch",
        )!!
        assertNull(patch.columnSpan)
        assertEquals(2, patch.rowSpan)
        // Partial span keeps the other span and the anchor.
        assertEquals(
            cell.copy(rowSpan = 2),
            DikcizWidgetOptionsCodec.resizedCell(cell, patch),
        )
        assertNull(
            DikcizWidgetOptionsCodec.parseSizePatch(
                JSONObject(), "widgetManage patch",
            ),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.parseSizePatch(
                    JSONObject("""{"size":{}}"""), "widgetManage patch",
                )
            }.contains("columnSpan"),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.parseSizePatch(
                    JSONObject("""{"size":{"columnSpan":0}}"""),
                    "widgetManage patch",
                )
            }.contains("columnSpan"),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.parseSizePatch(
                    JSONObject("""{"size":{"column":1}}"""),
                    "widgetManage patch",
                )
            }.contains("unknown key"),
        )
    }

    @Test
    fun htmlOptionsMergeIntoStatePreservingSiblings() {
        val widget = html(
            JSONObject(
                """{"keep":1,"options":{"columns":4,"custom":"x"}}""",
            ),
        )
        val patched = DikcizWidgetOptionsCodec.applyOptions(
            widget,
            optionsPatch("""{"iconSizeDp":40,"showLabels":false}"""),
        ) as HtmlHomeWidget
        assertEquals(1, patched.state.getInt("keep"))
        val options = patched.state.getJSONObject("options")
        assertEquals(4, options.getInt("columns"))
        assertEquals(40, options.getInt("iconSizeDp"))
        assertFalse(options.getBoolean("showLabels"))
        assertEquals("x", options.getString("custom"))
        // Original state object is not mutated.
        assertFalse(
            widget.state.getJSONObject("options").has("iconSizeDp"),
        )

        // Null clears back to auto; empty options object drops.
        val cleared = DikcizWidgetOptionsCodec.applyOptions(
            html(JSONObject("""{"options":{"columns":4}}""")),
            optionsPatch("""{"columns":null}"""),
        ) as HtmlHomeWidget
        assertFalse(cleared.state.has("options"))
    }

    @Test
    fun nativeOptionsApplyPerType() {
        val patchedSuggestions = DikcizWidgetOptionsCodec.applyOptions(
            suggestions(),
            optionsPatch(
                """{"columns":6,"iconSizeDp":32,"showLabels":false}""",
            ),
        ) as SuggestionsHomeWidget
        assertEquals(6, patchedSuggestions.columns)
        assertEquals(32, patchedSuggestions.iconSizeDp)
        assertFalse(patchedSuggestions.showLabels)
        // Why-labels stay a separate field.
        assertTrue(patchedSuggestions.showWhyLabels)

        val reset = DikcizWidgetOptionsCodec.applyOptions(
            patchedSuggestions,
            optionsPatch(
                """{"columns":null,"iconSizeDp":null,"showLabels":null}""",
            ),
        ) as SuggestionsHomeWidget
        assertNull(reset.columns)
        assertNull(reset.iconSizeDp)
        assertTrue(reset.showLabels)

        val patchedGroup = DikcizWidgetOptionsCodec.applyOptions(
            group(), optionsPatch("""{"columns":3}"""),
        ) as AppGroupHomeWidget
        assertEquals(3, patchedGroup.columns)
        assertNull(patchedGroup.iconSizeDp)
        assertTrue(patchedGroup.showLabels)

        val patchedApp = DikcizWidgetOptionsCodec.applyOptions(
            app(), optionsPatch("""{"iconSizeDp":64,"showLabels":false}"""),
        ) as AppHomeWidget
        assertEquals(64, patchedApp.iconSizeDp)
        assertFalse(patchedApp.showLabels)
    }

    @Test
    fun optionsRejectTypesWithoutIconGrid() {
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.applyOptions(
                    provider(), optionsPatch("""{"columns":4}"""),
                )
            }.contains("provider"),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.applyOptions(
                    scriptDashboard(), optionsPatch("""{"showLabels":false}"""),
                )
            }.contains("scriptDashboard"),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.applyOptions(
                    app(), optionsPatch("""{"columns":4}"""),
                )
            }.contains("app"),
        )
    }

    @Test
    fun persistedCodecOmitsDefaultsAndRoundTrips() {
        val defaults = JSONObject()
        DikcizWidgetOptionsCodec.writePersisted(defaults, null, null, true)
        assertEquals(0, defaults.length())
        assertNull(
            DikcizWidgetOptionsCodec.parsePersistedColumns(
                defaults, "widget",
            ),
        )
        assertNull(
            DikcizWidgetOptionsCodec.parsePersistedIconSizeDp(
                defaults, "widget",
            ),
        )
        assertTrue(
            DikcizWidgetOptionsCodec.parsePersistedShowLabels(
                defaults, "widget",
            ),
        )

        val written = JSONObject()
        DikcizWidgetOptionsCodec.writePersisted(written, 6, 32, false)
        assertEquals(
            6,
            DikcizWidgetOptionsCodec.parsePersistedColumns(written, "widget"),
        )
        assertEquals(
            32,
            DikcizWidgetOptionsCodec.parsePersistedIconSizeDp(
                written, "widget",
            ),
        )
        assertFalse(
            DikcizWidgetOptionsCodec.parsePersistedShowLabels(
                written, "widget",
            ),
        )
        // Explicit null in an old/hand-edited config means auto.
        val explicitNull = JSONObject(
            """{"columns":null,"iconSizeDp":null}""",
        )
        assertNull(
            DikcizWidgetOptionsCodec.parsePersistedColumns(
                explicitNull, "widget",
            ),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.parsePersistedColumns(
                    JSONObject("""{"columns":12}"""), "widget",
                )
            }.contains("columns"),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.parsePersistedShowLabels(
                    JSONObject("""{"showLabels":0}"""), "widget",
                )
            }.contains("boolean"),
        )
        assertTrue(
            assertInvalid {
                DikcizWidgetOptionsCodec.validatePersisted(9, null, "widget")
            }.contains("columns"),
        )
    }

    @Test
    fun documentsReportUnifiedShapeForEveryType() {
        val widgets = listOf(
            html(), app(), group(), suggestions(),
            provider(), scriptDashboard(),
        )
        widgets.forEach { widget ->
            val size = DikcizWidgetOptionsCodec.sizeDocument(widget)
            assertEquals(8, size.getInt("columnSpan"))
            assertEquals(3, size.getInt("rowSpan"))
            val options = DikcizWidgetOptionsCodec.optionsDocument(widget)
            assertTrue(options.has("columns"))
            assertTrue(options.has("iconSizeDp"))
            assertTrue(options.has("showLabels"))
            assertTrue(options.has("supported"))
        }
        val providerOptions =
            DikcizWidgetOptionsCodec.optionsDocument(provider())
        assertFalse(providerOptions.getBoolean("supported"))
        assertTrue(providerOptions.isNull("columns"))
        assertTrue(providerOptions.isNull("iconSizeDp"))
        assertTrue(providerOptions.isNull("showLabels"))

        val patched = DikcizWidgetOptionsCodec.applyOptions(
            suggestions(), optionsPatch("""{"columns":5}"""),
        )
        val options = DikcizWidgetOptionsCodec.optionsDocument(patched)
        assertTrue(options.getBoolean("supported"))
        assertEquals(5, options.getInt("columns"))
        assertTrue(options.isNull("iconSizeDp"))
        assertTrue(options.getBoolean("showLabels"))
    }

    @Test
    fun htmlStateOptionsSanitizeInvalidValues() {
        val widget = html(
            JSONObject(
                """{"options":{"columns":99,"iconSizeDp":40,""" +
                    """"showLabels":"no"}}""",
            ),
        )
        val options = DikcizWidgetOptionsCodec.optionsOf(widget)
        assertNull(options.columns)
        assertEquals(40, options.iconSizeDp)
        assertNull(options.showLabels)
    }

    @Test
    fun suggestionsCapacityHonoursColumnsOption() {
        // Span-derived: 8 columns of grid -> 4 per row.
        assertEquals(4, dikcizSuggestionWidgetColumns(8))
        assertEquals(4, dikcizSuggestionWidgetCapacity(8, 1))
        // Explicit columns override, total cap still 8.
        assertEquals(6, dikcizSuggestionWidgetColumns(8, 6))
        assertEquals(6, dikcizSuggestionWidgetCapacity(8, 1, 6))
        assertEquals(8, dikcizSuggestionWidgetCapacity(8, 2, 6))
        assertEquals(2, dikcizSuggestionWidgetCapacity(8, 1, 2))
    }
}
